package io.github.devpulse.server;

import com.typesafe.config.ConfigException;
import io.github.devpulse.bash.BashShell;
import io.github.devpulse.bash.DaemonManager;
import io.github.devpulse.execution.PlanManifest;
import io.github.devpulse.execution.RetryPlan;
import io.github.devpulse.execution.RunHistory;
import io.github.devpulse.execution.RunService;
import io.github.devpulse.execution.WorkflowFiles;
import io.github.devpulse.execution.WorkflowRun;
import io.github.devpulse.execution.workflow.WorkflowConfiguration;
import io.github.devpulse.server.api.RunResource;
import io.github.devpulse.server.config.AppConfig;
import io.github.devpulse.server.config.RunConfig;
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
    private final Path runs;
    private final AppConfig settings;
    private final Object admission = new Object();
    private boolean stopping;
    private int starting;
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
            WorkflowConfiguration config,
            io.github.devpulse.execution.workflow.WorkflowPlan plan,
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

    RunCoordinator(JdbiRunStore store, AppConfig settings) {
        this.store = store;
        this.settings = settings;
        this.runs = settings.runs();
    }

    public String reserve(RunResource.Submit request) {
        var prepared = prepare(request);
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
        synchronized (admission) {
            checkAdmission();
            submissions.put(id, new Submission(prepared));
        }
        return id;
    }

    public void start(String id) {
        synchronized (admission) {
            checkAdmission();
            startReserved(id);
        }
    }

    private void startReserved(String id) {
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
            starting++;
            try {
                executor.submit(() -> {
                    try {
                        start(submission);
                    } finally {
                        synchronized (admission) {
                            starting--;
                        }
                    }
                });
            } catch (RuntimeException exception) {
                starting--;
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

    public record Retried(RetryPlan plan, String runId) {}

    public Retried retry(RunHistory history, String id, RunResource.Retry request) {
        try {
            var parent = history.get(id).snapshot();
            if (isActive(id) || parent.finishedAt() == null) {
                throw new ApiException(409, "RETRY_REFUSED", "Wait for the parent run to finish.");
            }
            var manifest = RunRetry.manifest(history, id);
            var prepared =
                    prepare(
                            new RunResource.Submit(
                                    parent.workspace(),
                                    manifest.workflow().path(),
                                    request.jobs(),
                                    null,
                                    manifest.tags(),
                                    manifest.skipTags()));
            var plan =
                    RunRetry.plan(
                            parent,
                            manifest,
                            prepared.plan(),
                            prepared.shell().executable(),
                            request.fromScratch());
            if (request.dryRun()) {
                return new Retried(plan, null);
            }
            for (var instances : store.daemons(id).values()) {
                for (var instance : instances) {
                    if (instance.stoppedAt() == null && DaemonManager.mayBeRunning(instance)) {
                        throw new ApiException(
                                409,
                                "RETRY_REFUSED",
                                "Stop the parent run's daemons before retrying.");
                    }
                }
            }
            return new Retried(plan, submit(prepared, RunRetry.results(parent, plan)));
        } catch (IOException exception) {
            throw new ApiException(409, "RETRY_REFUSED", exception.getMessage());
        }
    }

    private PreparedRun prepare(RunResource.Submit request) {
        synchronized (admission) {
            checkAdmission();
        }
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
        if (request.bash() != null) {
            throw new ApiException(
                    400, "USAGE", "Bash is configured by the server, not the caller.");
        }
        if (jobs != null && (jobs <= 0 || jobs > settings.maxJobs())) {
            throw new ApiException(
                    400, "USAGE", "jobs must be between 1 and " + settings.maxJobs() + ".");
        }
        Path root;
        Path file;
        WorkflowConfiguration config;
        io.github.devpulse.execution.workflow.WorkflowPlan plan;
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
            config = WorkflowConfiguration.load(root, file);
            try {
                plan = config.plan().select(request.tags(), request.skipTags());
            } catch (IllegalArgumentException exception) {
                throw new ApiException(422, "CONFIG_GRAPH", exception.getMessage());
            }
            hash = ContentHash.sha256(config.content());
        } catch (ConfigException exception) {
            throw new ApiException(422, "CONFIG_INVALID", exception.getMessage());
        } catch (IOException | IllegalArgumentException exception) {
            throw new ApiException(422, "CONFIG_INVALID", exception.getMessage());
        }
        try {
            shell = BashShell.discover(settings.bash());
        } catch (IOException | IllegalArgumentException exception) {
            throw new ApiException(409, "ENVIRONMENT", exception.getMessage());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new ApiException(503, "INTERRUPTED", "Run submission was interrupted.");
        }
        return new PreparedRun(
                root,
                file,
                config,
                plan,
                hash,
                shell,
                jobs == null ? Math.min(RunConfig.DEFAULT_MAX_JOBS, settings.maxJobs()) : jobs);
    }

    private String submit(PreparedRun prepared) {
        return submit(prepared, RunService.Reuse.NONE);
    }

    private String submit(PreparedRun prepared, RunService.Reuse reuse) {
        var root = prepared.root();
        var file = prepared.file();
        var config = prepared.config();
        var plan = prepared.plan();
        var hash = prepared.hash();
        var shell = prepared.shell();
        synchronized (admission) {
            checkAdmission();
            if (!active.add(root)) {
                throw new ApiException(
                        409, "RUN_ACTIVE", "A run is already active in this workspace.");
            }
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
                                                            runs.resolve(id)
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
                                            runs,
                                            store,
                                            reuse)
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
                            var runDirectory = runs.resolve(id);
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
                    }
                    synchronized (admission) {
                        active.remove(root);
                        if (id != null) {
                            activeRuns.remove(id);
                        }
                    }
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

    public void requestStop() {
        synchronized (admission) {
            if (stopping) {
                return;
            }
            if (starting > 0 || !active.isEmpty()) {
                throw new ApiException(409, "RUN_ACTIVE", "Wait for active runs to finish.");
            }
            try {
                if (store.anyUnstoppedDaemon(DaemonManager::mayBeRunning)) {
                    throw new ApiException(
                            409,
                            "DAEMON_ACTIVE",
                            "Stop live or unverified daemons before stopping the server.");
                }
            } catch (IOException exception) {
                throw new ApiException(500, "INFRASTRUCTURE", exception.getMessage());
            }
            stopping = true;
        }
    }

    private void checkAdmission() {
        if (stopping) {
            throw new ApiException(503, "SERVER_STOPPING", "The server is shutting down.");
        }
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
