package io.github.devpulse.server;

import com.typesafe.config.ConfigException;
import io.github.devpulse.bash.BashShell;
import io.github.devpulse.execution.PlanManifest;
import io.github.devpulse.execution.PulseConfiguration;
import io.github.devpulse.execution.RunService;
import io.github.devpulse.execution.WorkflowFiles;
import io.github.devpulse.execution.WorkflowRun;
import io.github.devpulse.server.api.RunResource;
import io.github.devpulse.server.http.ApiException;
import io.github.devpulse.server.json.Json;
import io.github.devpulse.storage.jdbi.ContentHash;
import io.github.devpulse.storage.jdbi.JdbiRunStore;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Owns server-submitted runs and their lifecycle. */
public final class RunCoordinator implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(RunCoordinator.class);
    private final JdbiRunStore store;
    private final java.util.concurrent.ExecutorService executor =
            Executors.newVirtualThreadPerTaskExecutor();
    private final Set<Path> active = ConcurrentHashMap.newKeySet();
    private final ConcurrentHashMap<String, ActiveRun> activeRuns = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Submission> submissions = new ConcurrentHashMap<>();
    private static final long SUBMISSION_RETENTION_NANOS = TimeUnit.HOURS.toNanos(1);

    private record ActiveRun(Thread thread, AtomicBoolean cancelled) {}

    private record PreparedRun(
            Path root,
            Path file,
            PulseConfiguration config,
            io.github.devpulse.execution.PulsePlan plan,
            String hash,
            BashShell shell,
            int jobs) {}

    private static final class Submission {
        private final PreparedRun request;
        private final long created = System.nanoTime();
        private String state = "PENDING";
        private String runId;
        private String errorCode;
        private String errorMessage;
        private boolean cancelled;

        private Submission(PreparedRun request) {
            this.request = request;
        }

        private synchronized RunResource.SubmissionStatus status() {
            return new RunResource.SubmissionStatus(state, runId, errorCode, errorMessage);
        }
    }

    RunCoordinator(JdbiRunStore store) {
        this.store = store;
    }

    public String reserve(RunResource.Submit request) {
        submissions
                .entrySet()
                .removeIf(entry -> {
                    var submission = entry.getValue();
                    synchronized (submission) {
                        return System.nanoTime() - submission.created > SUBMISSION_RETENTION_NANOS
                                && !submission.state.equals("STARTING")
                                && (submission.runId == null || !isActive(submission.runId));
                    }
                });
        var id = UUID.randomUUID().toString();
        submissions.put(id, new Submission(prepare(request)));
        return id;
    }

    public void start(String id) {
        var submission = submission(id);
        synchronized (submission) {
            if (!submission.state.equals("PENDING")) {
                return;
            }
            if (System.nanoTime() - submission.created > SUBMISSION_RETENTION_NANOS) {
                submission.state = "FAILED";
                submission.errorCode = "INFRASTRUCTURE";
                submission.errorMessage = "Submission reservation expired.";
                return;
            }
            submission.state = "STARTING";
            try {
                executor.submit(() -> start(submission));
            } catch (RuntimeException exception) {
                submission.state = "FAILED";
                submission.errorCode = "INFRASTRUCTURE";
                submission.errorMessage = "Could not schedule submission: " + exception;
                throw exception;
            }
        }
    }

    private void start(Submission submission) {
        synchronized (submission) {
            if (submission.cancelled) {
                submission.state = "CANCELLED";
                return;
            }
        }
        try {
            var id = submit(submission.request);
            synchronized (submission) {
                submission.runId = id;
                if (submission.cancelled) {
                    cancel(id);
                    submission.state = "CANCELLED";
                } else {
                    submission.state = "STARTED";
                }
            }
        } catch (ApiException exception) {
            synchronized (submission) {
                submission.state = submission.cancelled ? "CANCELLED" : "FAILED";
                submission.errorCode = exception.code();
                submission.errorMessage = exception.getMessage();
            }
        } catch (RuntimeException exception) {
            LOGGER.error("Run submission failed", exception);
            synchronized (submission) {
                submission.state = "FAILED";
                submission.errorCode = "INFRASTRUCTURE";
                submission.errorMessage = exception.toString();
            }
        }
    }

    public RunResource.SubmissionStatus submissionStatus(String id) {
        return submission(id).status();
    }

    public void cancelSubmission(String id) {
        var submission = submission(id);
        synchronized (submission) {
            submission.cancelled = true;
            if (submission.runId != null) {
                cancel(submission.runId);
            }
            if (!submission.state.equals("STARTING")) {
                submission.state = "CANCELLED";
            }
        }
    }

    private Submission submission(String id) {
        var submission = submissions.get(id);
        if (submission == null) {
            throw new ApiException(404, "TARGET_INVALID", "Submission not found.");
        }
        return submission;
    }

    public String submit(RunResource.Submit request) {
        return submit(prepare(request));
    }

    private PreparedRun prepare(RunResource.Submit request) {
        if (request == null
                || request.execution() == null
                || request.execution().directory() == null
                || request.execution().directory().isBlank()
                || request.workflow() == null
                || request.workflow().name() == null
                || request.workflow().name().isBlank()) {
            throw new ApiException(400, "USAGE", "execution.directory and workflow are required.");
        }
        var directory = request.execution().directory();
        var jobs = request.jobs();
        var bash = request.bash();
        if (jobs != null && jobs <= 0) {
            throw new ApiException(400, "USAGE", "jobs must be positive.");
        }
        Path root;
        Path file;
        PulseConfiguration config;
        io.github.devpulse.execution.PulsePlan plan;
        String hash;
        BashShell shell;
        try {
            if (!Path.of(directory).isAbsolute()) {
                throw new ApiException(400, "USAGE", "execution.directory must be absolute.");
            }
            root = Path.of(directory).toRealPath();
            file =
                    WorkflowFiles.resolve(
                            root, request.workflow().source(), request.workflow().name());
            config = PulseConfiguration.load(root, file);
            plan = config.plan();
            hash = ContentHash.sha256(config.content());
        } catch (ConfigException exception) {
            throw new ApiException(422, "CONFIG_INVALID", exception.getMessage());
        } catch (IOException | IllegalArgumentException exception) {
            throw new ApiException(422, "CONFIG_INVALID", exception.getMessage());
        }
        try {
            shell = BashShell.discover(bash == null ? null : Path.of(bash));
        } catch (IOException | IllegalArgumentException exception) {
            throw new ApiException(409, "ENVIRONMENT", exception.getMessage());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new ApiException(503, "INTERRUPTED", "Run submission was interrupted.");
        }
        return new PreparedRun(root, file, config, plan, hash, shell, jobs == null ? 4 : jobs);
    }

    private String submit(PreparedRun prepared) {
        var root = prepared.root();
        var file = prepared.file();
        var config = prepared.config();
        var plan = prepared.plan();
        var hash = prepared.hash();
        var shell = prepared.shell();
        if (!active.add(root)) {
            throw new ApiException(409, "RUN_ACTIVE", "A run is already active in this workspace.");
        }
        var started = new CompletableFuture<String>();
        var path = file.startsWith(root) ? root.relativize(file).toString() : file.toString();
        try {
            executor.submit(() -> {
                var console = new RunConsole();
                var output = new PrintWriter(console);
                var runId = new AtomicReference<String>();
                WorkflowRun.Result result = null;
                String errorCode = null;
                String errorMessage = null;
                boolean interrupted = false;
                try {
                    result =
                            RunService.execute(
                                            shell,
                                            root,
                                            config.workflowId(),
                                            new PlanManifest.WorkflowRef(
                                                    config.workflowId(),
                                                    path,
                                                    null,
                                                    hash,
                                                    WorkflowFiles.source(root, file),
                                                    config.content()),
                                            plan,
                                            prepared.jobs(),
                                            output,
                                            id -> {
                                                runId.set(id);
                                                try {
                                                    console.open(
                                                            root.resolve(".devpulse")
                                                                    .resolve("runs")
                                                                    .resolve(id)
                                                                    .resolve("console.log"));
                                                } catch (IOException exception) {
                                                    throw new UncheckedIOException(exception);
                                                }
                                                activeRuns.put(
                                                        id,
                                                        new ActiveRun(
                                                                Thread.currentThread(),
                                                                new AtomicBoolean()));
                                                started.complete(id);
                                            },
                                            store)
                                    .result();
                } catch (IOException | RuntimeException exception) {
                    errorCode = "INFRASTRUCTURE";
                    errorMessage = exception.toString();
                    started.completeExceptionally(exception);
                    LOGGER.error("Run failed in workspace {}", root, exception);
                } catch (InterruptedException exception) {
                    interrupted = true;
                    errorCode = "INTERRUPTED";
                    errorMessage = "Run was interrupted.";
                    started.completeExceptionally(exception);
                    LOGGER.warn("Run interrupted in workspace {}", root);
                } catch (Error error) {
                    errorCode = "INFRASTRUCTURE";
                    errorMessage = error.toString();
                    started.completeExceptionally(error);
                    throw error;
                } finally {
                    interrupted |= Thread.interrupted();
                    output.close();
                    if (output.checkError() && errorCode == null) {
                        errorCode = "INFRASTRUCTURE";
                        errorMessage = "Cannot write run console.";
                    }
                    var id = runId.get();
                    if (id != null) {
                        try {
                            var runDirectory =
                                    root.resolve(".devpulse").resolve("runs").resolve(id);
                            var temporary = runDirectory.resolve("completion.tmp");
                            Files.writeString(
                                    temporary,
                                    Json.toJson(
                                            new RunResource.Completion(
                                                    result, errorCode, errorMessage)));
                            Files.move(
                                    temporary,
                                    runDirectory.resolve("completion.json"),
                                    StandardCopyOption.ATOMIC_MOVE);
                        } catch (IOException | RuntimeException exception) {
                            LOGGER.error("Could not save completion for run {}", id, exception);
                        }
                        activeRuns.remove(id);
                    }
                    active.remove(root);
                    if (interrupted) {
                        Thread.currentThread().interrupt();
                    }
                }
            });
        } catch (RuntimeException exception) {
            active.remove(root);
            throw exception;
        }

        try {
            return started.get();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new ApiException(503, "INTERRUPTED", "Run submission was interrupted.");
        } catch (ExecutionException exception) {
            throw new ApiException(500, "INFRASTRUCTURE", "Could not start the run.");
        }
    }

    public void cancel(String id) {
        var activeRun = activeRuns.get(id);
        if (activeRun != null) {
            if (activeRun.cancelled().compareAndSet(false, true)) {
                activeRun.thread().interrupt();
            }

            return;
        }
        try {
            var run =
                    store.run(id)
                            .orElseThrow(() ->
                                    new ApiException(404, "TARGET_INVALID", "Run not found."));
            if ("RUNNING".equals(run.state()) || "PENDING".equals(run.state())) {
                throw new ApiException(409, "RUN_NOT_ACTIVE", "Run is not owned by this server.");
            }
        } catch (IOException exception) {
            throw new ApiException(500, "INFRASTRUCTURE", exception.getMessage());
        }
    }

    public boolean isActive(String id) {
        return activeRuns.containsKey(id);
    }

    @Override
    public void close() throws IOException {
        executor.shutdownNow();
        try {
            if (!executor.awaitTermination(30, TimeUnit.SECONDS)) {
                throw new IOException("Timed out waiting for active runs to stop.");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while stopping active runs.", exception);
        }
    }
}
