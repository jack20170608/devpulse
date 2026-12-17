package io.github.devpulse.bash;

import io.github.devpulse.core.dag.DagDaemon;
import io.github.devpulse.core.dag.TaskContext;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

public final class BashTaskAdapter {
    private final PrintWriter out;
    private final TaskHistory history;
    private final DaemonManager daemons;

    public BashTaskAdapter(BashShell bash, Path directory, PrintWriter out) {
        this(bash, directory, out, null);
    }

    public BashTaskAdapter(BashShell bash, Path directory, PrintWriter out, TaskHistory history) {
        var root = Objects.requireNonNull(directory, "directory").toAbsolutePath().normalize();
        this.out = Objects.requireNonNull(out, "out");
        this.history = history;
        daemons =
                history == null
                        ? new DaemonManager(bash, root)
                        : new DaemonManager(history, bash, root);
    }

    public DagDaemon<ProcessHandle> daemon(
            String command, BashTaskDefinition.Daemon configuration) {
        var script = script(command);
        Objects.requireNonNull(configuration, "configuration");
        script(configuration.readyCommand());
        if (configuration.stopCommand() != null) {
            script(configuration.stopCommand());
        }
        return context ->
                start(
                        new BashTaskDefinition(context.taskId(), script, List.of(), configuration),
                        context);
    }

    /** SHA-256 over the resolved inputs in variable-name order; values never leave this digest. */
    public static String inputDigest(Map<String, String> environment) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            for (var entry : new TreeMap<>(environment).entrySet()) {
                digest.update(entry.getKey().getBytes(StandardCharsets.UTF_8));
                digest.update((byte) 0);
                digest.update(entry.getValue().getBytes(StandardCharsets.UTF_8));
                digest.update((byte) 0);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is required by every JRE", exception);
        }
    }

    private DagDaemon.Handle<ProcessHandle> start(BashTaskDefinition task, TaskContext context)
            throws IOException, InterruptedException {
        try (var taskLog =
                history == null
                        ? TaskLog.discard()
                        : history.openLog(task.name(), context.attempt() > 1)) {
            context.checkCancelled();
            if (history != null) {
                history.started(task.name());
            }
            context.checkCancelled();
            var handle = daemons.start(task, context.daemonOptions(), context.attempt());
            event(taskLog, task.name(), "INFO", "Daemon started; waiting for readiness.");
            return new DagDaemon.Handle<>() {
                @Override
                public ProcessHandle value() {
                    return handle.value();
                }

                @Override
                public DagDaemon.Health check() throws Exception {
                    try {
                        return handle.check();
                    } catch (IOException exception) {
                        context.failRun(exception);
                        throw exception;
                    }
                }
            };
        } catch (IOException exception) {
            context.failRun(exception);
            throw exception;
        }
    }

    private void event(TaskLog taskLog, String task, String level, String message)
            throws IOException {
        taskLog.event(level, message);
        console(task, message);
    }

    private void console(String task, String message) {
        synchronized (out) {
            out.println("[" + task + "] " + message);
            out.flush();
        }
    }

    private static String script(String command) {
        Objects.requireNonNull(command, "command");
        if (command.isBlank()) {
            throw new IllegalArgumentException("Bash scripts must not be blank.");
        }
        return command.replace("\r\n", "\n");
    }
}
