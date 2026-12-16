package io.github.devpulse.execution;

import io.github.devpulse.bash.BashProcessExecutor;
import io.github.devpulse.bash.BashShell;
import io.github.devpulse.bash.BashTaskAdapter;
import io.github.devpulse.bash.TaskHistory;
import io.github.devpulse.bash.TaskLog;
import io.github.devpulse.bash.TaskOutputs;
import io.github.devpulse.core.dag.DagDaemon;
import io.github.devpulse.core.dag.DagTask;
import io.github.devpulse.core.dag.TaskContext;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/** Evaluates variables and runs one L2 task: when, loop, retries, until and failed_when. */
public final class TaskRuntime {
    private final BashShell shell;
    private final Path directory;
    private final PrintWriter console;
    private final TaskHistory history;
    private final Map<String, Object> workflowVars;
    private final Map<String, Object> registers = new ConcurrentHashMap<>();
    private final BashTaskAdapter daemonAdapter;

    public TaskRuntime(
            BashShell shell,
            Path directory,
            PrintWriter console,
            TaskHistory history,
            Map<String, Object> workflowVars) {
        this.shell = Objects.requireNonNull(shell, "shell");
        this.directory = Objects.requireNonNull(directory, "directory").toAbsolutePath().normalize();
        this.console =
                console == null ? new PrintWriter(Writer.nullWriter()) : console;
        this.history = history;
        this.workflowVars =
                workflowVars == null ? Map.of() : java.util.Collections.unmodifiableMap(workflowVars);
        this.daemonAdapter = new BashTaskAdapter(this.shell, this.directory, this.console, history);
    }

    public DagTask<TaskResult> task(WorkflowTask task, TaskResult previous) {
        Objects.requireNonNull(task, "task");
        return context -> {
            if (previous != null) {
                if (task.register() != null) {
                    registers.put(task.register(), previous.toMap());
                }
                return previous;
            }
            return execute(task, context);
        };
    }

    public DagDaemon<ProcessHandle> daemon(WorkflowTask task) {
        Objects.requireNonNull(task, "task");
        if (!(task.action() instanceof TaskAction.Daemon action)) {
            throw new IllegalArgumentException("Only daemon tasks can be bound as daemons.");
        }
        return context -> {
            context.checkCancelled();
            var scope = baseScope(task, null, null);
            var run = ExpressionEngine.render(action.run(), scope);
            var spec = action.spec();
            var ready = ExpressionEngine.render(spec.readyCommand(), scope);
            var stop =
                    spec.stopCommand() == null
                            ? null
                            : ExpressionEngine.render(spec.stopCommand(), scope);
            var rendered =
                    new TaskAction.Daemon(
                            run,
                            new TaskAction.DaemonSpec(
                                    ready,
                                    spec.readyTimeout(),
                                    spec.checkInterval(),
                                    spec.checkTimeout(),
                                    stop,
                                    spec.stopTimeout()));
            return daemonAdapter.daemon(rendered.run(), rendered.toBash()).start(context);
        };
    }

    private TaskResult execute(WorkflowTask task, TaskContext context) throws Exception {
        context.checkCancelled();
        try (var log = openLog(task)) {
            if (history != null) {
                history.started(task.id());
            }
            List<Object> items = null;
            var isLoop = task.loop() != null;
            if (isLoop) {
                var raw = ExpressionEngine.templateValue(task.loop(), baseScope(task, null, null));
                if (!(raw instanceof List<?> list)) {
                    throw new ExpressionEngine.ExpressionException("loop must produce a list.");
                }
                items = new ArrayList<>(list);
            }
            if (!isLoop) {
                var scope = baseScope(task, null, null);
                if (task.when() != null
                        && !ExpressionEngine.evaluateBoolean(task.when(), scope)) {
                    var skipped = TaskResult.skipped(null);
                    event(log, task, "INFO", "Skipped: when evaluated to false.");
                    if (task.register() != null) {
                        registers.put(task.register(), skipped.toMap());
                    }
                    return skipped;
                }
                var result = executeItem(task, context, scope, null, log);
                if (result.failed()) {
                    throw new TaskFailure(result);
                }
                if (task.register() != null) {
                    registers.put(task.register(), result.toMap());
                }
                return result;
            }
            var results = new ArrayList<TaskResult>();
            for (var index = 0; index < items.size(); index++) {
                context.checkCancelled();
                var item = items.get(index);
                var loop =
                        Map.<String, Object>of(
                                "index", index + 1,
                                "index0", index,
                                "first", index == 0,
                                "last", index == items.size() - 1);
                var scope = baseScope(task, item, loop);
                if (task.when() != null
                        && !ExpressionEngine.evaluateBoolean(task.when(), scope)) {
                    results.add(TaskResult.skipped(item));
                    event(log, task, "INFO", "Skipped item " + (index + 1) + ": when is false.");
                    continue;
                }
                var result = executeItem(task, context, scope, item, log);
                results.add(result);
                if (result.failed()) {
                    var aggregate = aggregate(results);
                    if (task.register() != null) {
                        registers.put(task.register(), loopMap(aggregate));
                    }
                    throw new TaskFailure(aggregate);
                }
            }
            var aggregate = aggregate(results);
            if (task.register() != null) {
                registers.put(task.register(), loopMap(aggregate));
            }
            return aggregate;
        } catch (ExpressionEngine.ExpressionException exception) {
            if (history != null) {
                try (var log = openLog(task)) {
                    event(log, task, "ERROR", exception.getMessage());
                }
            }
            throw new TaskFailure(
                    TaskResult.failed(exception.getMessage(), 1, "", exception.getMessage(), 0, null));
        }
    }

    private TaskResult executeItem(
            WorkflowTask task,
            TaskContext context,
            Map<String, Object> scope,
            Object item,
            TaskLog log)
            throws Exception {
        var attempts = task.retries();
        var last = (TaskResult) null;
        for (var attempt = 1; attempt <= attempts; attempt++) {
            context.checkCancelled();
            var attemptScope = new LinkedHashMap<>(scope);
            var raw = runAction(task, context, attemptScope, log);
            var baseResult =
                    new TaskResult(
                            raw.failed() ? TaskOutcome.FAILED : TaskOutcome.SUCCESS,
                            raw.rc(),
                            raw.stdout(),
                            raw.stderr(),
                            attempt,
                            raw.outputs(),
                            item,
                            List.of(),
                            raw.error());
            var failed = baseResult.failed();
            if (task.failedWhen() != null) {
                var resultScope = new LinkedHashMap<>(attemptScope);
                resultScope.put("result", baseResult.toMap());
                failed = ExpressionEngine.evaluateBoolean(task.failedWhen(), resultScope);
            }
            var untilTrue = true;
            if (task.until() != null) {
                var resultScope = new LinkedHashMap<>(attemptScope);
                resultScope.put("result", baseResult.toMap());
                untilTrue = ExpressionEngine.evaluateBoolean(task.until(), resultScope);
            }
            var untilFailed = task.until() != null && !untilTrue;
            if (untilFailed && attempt == attempts) {
                failed = true;
            }
            if (failed && baseResult.error() == null) {
                baseResult =
                        new TaskResult(
                                TaskOutcome.FAILED,
                                baseResult.rc(),
                                baseResult.stdout(),
                                baseResult.stderr(),
                                attempt,
                                baseResult.outputs(),
                                item,
                                List.of(),
                                untilFailed ? "until condition was not satisfied." : "Task failed.");
            }
            var level = failed ? "ERROR" : "INFO";
            var message =
                    "Attempt " + attempt + " finished with rc=" + baseResult.rc() + ".";
            if (task.until() != null) {
                message += " until=" + untilTrue + ".";
            }
            event(log, task, level, message);
            var finalFailed = failed || untilFailed;
            if (!finalFailed || attempt == attempts) {
                if (finalFailed && baseResult.error() == null) {
                    baseResult =
                            new TaskResult(
                                    TaskOutcome.FAILED,
                                    baseResult.rc(),
                                    baseResult.stdout(),
                                    baseResult.stderr(),
                                    attempt,
                                    baseResult.outputs(),
                                    item,
                                    List.of(),
                                    task.until() != null && !untilTrue
                                            ? "until condition was not satisfied."
                                            : "Task failed.");
                }
                if (finalFailed) {
                    return new TaskResult(
                            TaskOutcome.FAILED,
                            baseResult.rc(),
                            baseResult.stdout(),
                            baseResult.stderr(),
                            attempt,
                            baseResult.outputs(),
                            item,
                            List.of(),
                            baseResult.error());
                }
                return new TaskResult(
                        TaskOutcome.SUCCESS,
                        baseResult.rc(),
                        baseResult.stdout(),
                        baseResult.stderr(),
                        attempt,
                        baseResult.outputs(),
                        item,
                        List.of(),
                        null);
            }
            if (!task.delay().isZero()) {
                Thread.sleep(task.delay().toMillis());
            }
        }
        throw new IllegalStateException("unreachable");
    }

    private TaskResult runAction(
            WorkflowTask task, TaskContext context, Map<String, Object> scope, TaskLog log)
            throws Exception {
        return switch (task.action()) {
            case TaskAction.Shell shellAction -> runShell(task, shellAction, context, scope, log);
            case TaskAction.Debug debug -> {
                var msg = ExpressionEngine.render(debug.msg(), scope);
                writeTranscript(log, task, msg, "");
                yield new TaskResult(
                        TaskOutcome.SUCCESS, 0, msg, "", 1, Map.of(), null, List.of(), null);
            }
            case TaskAction.Assert assertion -> {
                var ok = ExpressionEngine.evaluateBoolean(assertion.that(), scope);
                if (ok) {
                    yield new TaskResult(
                            TaskOutcome.SUCCESS, 0, "", "", 1, Map.of(), null, List.of(), null);
                }
                var msg =
                        assertion.msg() == null || assertion.msg().isBlank()
                                ? "Assertion failed."
                                : ExpressionEngine.render(assertion.msg(), scope);
                writeTranscript(log, task, "", msg);
                yield new TaskResult(
                        TaskOutcome.FAILED, 1, "", msg, 1, Map.of(), null, List.of(), msg);
            }
            case TaskAction.Fail failure -> {
                var msg = ExpressionEngine.render(failure.msg(), scope);
                writeTranscript(log, task, "", msg);
                yield new TaskResult(
                        TaskOutcome.FAILED, 1, "", msg, 1, Map.of(), null, List.of(), msg);
            }
            case TaskAction.Daemon ignored ->
                    throw new IllegalArgumentException("Daemon tasks are bound separately.");
        };
    }

    private TaskResult runShell(
            WorkflowTask task,
            TaskAction.Shell action,
            TaskContext context,
            Map<String, Object> scope,
            TaskLog log)
            throws Exception {
        var command = ExpressionEngine.render(action.command(), scope);
        var environment = new LinkedHashMap<String, String>();
        for (var entry : task.environment().entrySet()) {
            environment.put(entry.getKey(), ExpressionEngine.render(entry.getValue(), scope));
        }
        var cwd = directory;
        if (task.chdir() != null) {
            var rendered = ExpressionEngine.render(task.chdir(), scope);
            var path = Path.of(rendered);
            if (path.isAbsolute()) {
                throw new ExpressionEngine.ExpressionException(
                        "chdir must be relative to the workspace: " + rendered);
            }
            cwd = directory.resolve(path).normalize();
            if (!cwd.startsWith(directory)) {
                throw new ExpressionEngine.ExpressionException(
                        "chdir escapes the workspace: " + rendered);
            }
        }
        Path outputFile = null;
        try {
            outputFile = Files.createTempFile("devpulse-output-", ".env");
            Files.write(outputFile, new byte[0]);
            environment.put(
                    BashTaskAdapter.OUTPUT_VARIABLE,
                    outputFile.toString().replace('\\', '/'));
            if (history != null) {
                history.inputDigest(task.id(), BashTaskAdapter.inputDigest(environment));
            }
            event(log, task, "INFO", "Started.");
            var execution =
                    BashProcessExecutor.run(
                            shell,
                            cwd,
                            command,
                            environment,
                            task.timeout(),
                            line -> writeStreamedLine(log, task, line),
                            line -> writeStreamedLine(log, task, line));
            if (history != null) {
                history.processExited(task.id(), execution.exitCode());
            }
            var outputs = Map.<String, String>of();
            String error = null;
            if (execution.timedOut()) {
                error = "Task timed out.";
            } else if (execution.exitCode() == 0) {
                try {
                    outputs = TaskOutputs.read(outputFile, task.outputs());
                } catch (TaskOutputs.Invalid invalid) {
                    error = invalid.getMessage();
                }
            }
            if (error == null && execution.exitCode() != 0) {
                error = "Bash exited with code " + execution.exitCode() + ".";
            }
            event(
                    log,
                    task,
                    execution.exitCode() == 0 && error == null ? "INFO" : "ERROR",
                    "Finished with exit code " + execution.exitCode() + ".");
            return new TaskResult(
                    error == null ? TaskOutcome.SUCCESS : TaskOutcome.FAILED,
                    execution.exitCode(),
                    execution.stdout(),
                    execution.stderr(),
                    1,
                    outputs,
                    null,
                    List.of(),
                    error);
        } catch (IOException exception) {
            context.failRun(exception);
            throw exception;
        } finally {
            if (outputFile != null) {
                Files.deleteIfExists(outputFile);
            }
        }
    }

    private TaskLog openLog(WorkflowTask task) throws IOException {
        return history == null ? TaskLog.discard() : history.openLog(task.id(), false);
    }

    private Map<String, Object> baseScope(
            WorkflowTask task, Object item, Map<String, Object> loop) {
        var scope = new LinkedHashMap<String, Object>();
        scope.putAll(workflowVars);
        scope.putAll(registers);
        for (var entry : task.vars().entrySet()) {
            scope.put(entry.getKey(), ExpressionEngine.templateValue(entry.getValue(), scope));
        }
        scope.putAll(registers);
        if (loop != null) {
            scope.put("item", item);
            scope.put("loop", loop);
        }
        return scope;
    }

    private static TaskResult aggregate(List<TaskResult> results) {
        var anyFailed = results.stream().anyMatch(TaskResult::failed);
        var allSkipped =
                !results.isEmpty() && results.stream().allMatch(r -> r.skipped());
        var last = results.isEmpty() ? null : results.get(results.size() - 1);
        var attempts = results.stream().mapToInt(TaskResult::attempts).sum();
        var outcome =
                anyFailed ? TaskOutcome.FAILED : allSkipped ? TaskOutcome.SKIPPED : TaskOutcome.SUCCESS;
        return new TaskResult(
                outcome,
                last == null ? 0 : last.rc(),
                last == null ? "" : last.stdout(),
                last == null ? "" : last.stderr(),
                attempts,
                last == null ? Map.of() : last.outputs(),
                null,
                List.copyOf(results),
                anyFailed ? (last == null ? "Task failed." : last.error()) : null);
    }

    private static Map<String, Object> loopMap(TaskResult aggregate) {
        var map = new LinkedHashMap<String, Object>();
        map.put("results", aggregate.results().stream().map(TaskResult::toMap).toList());
        map.put("failed", aggregate.outcome() == TaskOutcome.FAILED);
        map.put("skipped", aggregate.outcome() == TaskOutcome.SKIPPED);
        map.put(
                "attempts",
                aggregate.results().stream().map(TaskResult::attempts).toList());
        return map;
    }

    private void event(TaskLog log, WorkflowTask task, String level, String message)
            throws IOException {
        log.event(level, message);
        synchronized (console) {
            console.println("[" + task.id() + "] " + message);
            console.flush();
        }
    }

    private void writeStreamedLine(TaskLog log, WorkflowTask task, String line) {
        try {
            var transcript = log.transcript();
            synchronized (transcript) {
                transcript.write(line);
                transcript.write('\n');
                transcript.flush();
            }
            synchronized (console) {
                console.println("[" + task.id() + "] " + line);
                console.flush();
            }
        } catch (IOException exception) {
            throw new java.io.UncheckedIOException(exception);
        }
    }

    private void writeTranscript(TaskLog log, WorkflowTask task, String stdout, String stderr)
            throws IOException {
        var transcript = log.transcript();
        writeLines(transcript, console, task, stdout);
        writeLines(transcript, console, task, stderr);
    }

    private void writeLines(
            BufferedWriter transcript, PrintWriter out, WorkflowTask task, String text)
            throws IOException {
        if (text == null || text.isEmpty()) {
            return;
        }
        for (var line : text.replace("\r\n", "\n").split("\n", -1)) {
            transcript.write(line);
            transcript.write('\n');
            transcript.flush();
            synchronized (out) {
                out.println("[" + task.id() + "] " + line);
                out.flush();
            }
        }
    }
}
