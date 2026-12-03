package io.github.devpulse.server;

import com.typesafe.config.ConfigException;
import io.github.devpulse.bash.BashShell;
import io.github.devpulse.execution.PlanManifest;
import io.github.devpulse.execution.PulseConfiguration;
import io.github.devpulse.execution.RunService;
import io.github.devpulse.server.http.ApiException;
import io.github.devpulse.storage.jdbi.ContentHash;
import io.github.devpulse.storage.jdbi.JdbiRunStore;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Owns server-submitted runs and their lifecycle. */
public final class RunCoordinator implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(RunCoordinator.class);
    private final JdbiRunStore store;
    private final java.util.concurrent.ExecutorService executor =
            Executors.newVirtualThreadPerTaskExecutor();
    private final Set<Path> active = ConcurrentHashMap.newKeySet();

    RunCoordinator(JdbiRunStore store) {
        this.store = store;
    }

    public String submit(String directory, String workflow, Integer jobs, String bash) {
        if (directory == null || workflow == null || workflow.isBlank()) {
            throw new ApiException(400, "USAGE", "directory and workflow are required.");
        }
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
            root = Path.of(directory).toRealPath();
            file = Path.of(workflow);
            file = (file.isAbsolute() ? file : root.resolve(file)).normalize();
            config = PulseConfiguration.load(root, file);
            plan = config.plan();
            hash = ContentHash.sha256(Files.readString(file));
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
        if (!active.add(root)) {
            throw new ApiException(409, "RUN_ACTIVE", "A run is already active in this workspace.");
        }
        var started = new CompletableFuture<String>();
        var path = file.startsWith(root) ? root.relativize(file).toString() : file.toString();
        try {
            executor.submit(() -> {
                try (var output = new PrintWriter(Writer.nullWriter())) {
                    RunService.execute(
                            shell,
                            root,
                            config.workflowId(),
                            new PlanManifest.WorkflowRef(config.workflowId(), path, null, hash),
                            plan,
                            jobs == null ? 4 : jobs,
                            output,
                            started::complete,
                            store);
                } catch (IOException | RuntimeException exception) {
                    started.completeExceptionally(exception);
                    LOGGER.error("Run failed in workspace {}", root, exception);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    started.completeExceptionally(exception);
                    LOGGER.warn("Run interrupted in workspace {}", root);
                } catch (Error error) {
                    started.completeExceptionally(error);
                    throw error;
                } finally {
                    active.remove(root);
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
