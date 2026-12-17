package io.github.devpulse.bash;

import io.github.devpulse.core.dag.DagDaemon;
import io.github.devpulse.core.dag.DagTask;
import io.github.devpulse.core.dag.TaskContext;
import io.github.devpulse.core.dag.TaskKey;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

public final class BashTaskAdapter {
    public static final class ExitFailure extends Exception {
        private final int exitCode;

        ExitFailure(int exitCode) {
            super("Bash exited with code " + exitCode + ".");
            this.exitCode = exitCode;
        }

        public int exitCode() {
            return exitCode;
        }
    }

    private final BashExecutor executor;
    private final Path directory;
    private final PrintWriter out;
    private final TaskHistory history;
    private final DaemonManager daemons;

    public BashTaskAdapter(BashShell bash, Path directory, PrintWriter out) {
        this(bash, directory, out, null);
    }

    public BashTaskAdapter(BashShell bash, Path directory, PrintWriter out, TaskHistory history) {
        executor = new BashExecutor(Objects.requireNonNull(bash, "bash"), out);
        this.directory =
                Objects.requireNonNull(directory, "directory").toAbsolutePath().normalize();
        this.out = Objects.requireNonNull(out, "out");
        this.history = history;
        daemons =
                history == null
                        ? new DaemonManager(bash, this.directory)
                        : new DaemonManager(history, bash, this.directory);
    }

    /**
     * Binds a batch task. Its inputs reach Bash as environment variables, and its declared outputs
     * are read from the file named by {@code DEVPULSE_OUTPUT} once the script exits successfully.
     */
    public DagTask<BashResult> task(BashTaskDefinition definition) {
        Objects.requireNonNull(definition, "definition");
        if (definition.daemon() != null) {
            throw new IllegalArgumentException("Daemon tasks are bound with daemon().");
        }
        var script = script(definition.command());
        return context -> execute(definition, script, context);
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

    private BashResult execute(BashTaskDefinition definition, String command, TaskContext context)
            throws Exception {
        var name = context.taskId();
        Path outputFile = null;
        try {
            context.checkCancelled();
            var environment = environment(definition, context);
            if (history != null && !environment.isEmpty()) {
                history.inputDigest(name, inputDigest(environment));
            }
            if (history != null) {
                history.started(name);
            }
            try (var taskLog =
                    history == null
                            ? TaskLog.discard()
                            : history.openLog(name, context.attempt() > 1)) {
                context.checkCancelled();
                outputFile = outputFile(name, context.attempt());
                event(taskLog, name, "INFO", "Started.");
                try {
                    var request =
                            new BashExecutor.Request(
                                    name,
                                    command,
                                    directory,
                                    environment,
                                    null,
                                    outputFile,
                                    definition.outputs());
                    var result = executor.execute(request, taskLog, true);
                    int code = result.exitCode();
                    if (history != null) history.processExited(name, code);
                    event(
                            taskLog,
                            name,
                            code == 0 ? "INFO" : "ERROR",
                            "Finished with exit code " + code + ".");
                    if (code != 0) throw new ExitFailure(code);
                    return result;
                } catch (TaskOutputs.Invalid exception) {
                    event(taskLog, name, "ERROR", exception.getMessage());
                    throw exception;
                }
            }
        } catch (IOException exception) {
            context.failRun(exception);
            throw exception;
        } finally {
            if (history == null && outputFile != null) {
                Files.deleteIfExists(outputFile);
            }
        }
    }

    /**
     * Resolves a task's inputs; a referenced output is read from the direct dependency's result.
     */
    private static Map<String, String> environment(
            BashTaskDefinition definition, TaskContext context) {
        var environment = new LinkedHashMap<String, String>();
        for (var entry : definition.inputs().entrySet()) {
            var value =
                    switch (entry.getValue()) {
                        case TaskInput.Literal literal -> literal.value();
                        case TaskInput.OutputRef reference ->
                                context.result(TaskKey.of(reference.task(), BashResult.class))
                                        .outputs()
                                        .get(reference.key());
                    };
            if (value == null) {
                throw new IllegalStateException(
                        "Input " + entry.getKey() + " refers to an output that was not produced.");
            }
            environment.put(entry.getKey(), value);
        }
        return environment;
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

    /** A fresh, empty file per attempt, so a failed attempt never leaks outputs into the next. */
    private Path outputFile(String name, int attempt) throws IOException {
        if (history == null) {
            return Files.createTempFile("devpulse-output-", ".env");
        }
        var outputs = Files.createDirectories(history.directory().resolve("outputs"));
        return outputs.resolve(history.taskId(name) + "." + attempt + ".env");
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
