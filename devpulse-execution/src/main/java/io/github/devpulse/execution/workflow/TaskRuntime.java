package io.github.devpulse.execution.workflow;

import io.github.devpulse.bash.BashExecutor;
import io.github.devpulse.bash.BashResult;
import io.github.devpulse.bash.BashShell;
import io.github.devpulse.bash.BashTaskAdapter;
import io.github.devpulse.bash.BashTaskDefinition;
import io.github.devpulse.bash.TaskHistory;
import io.github.devpulse.bash.TaskLog;
import io.github.devpulse.bash.TaskOutputs;
import io.github.devpulse.core.dag.DagDaemon;
import io.github.devpulse.core.dag.TaskContext;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeoutException;

/** The execution policy of one run. Core sees a single invocation per node. */
public final class TaskRuntime {
    public static final class Failure extends Exception {
        private final TaskResult result;

        private Failure(String message, TaskResult result, Throwable cause) {
            super(message, cause);
            this.result = result;
        }

        public TaskResult result() {
            return result;
        }
    }

    private record Attempt(TaskResult result, String error) {}

    private final RegisterStore registers;
    private final BashExecutor bash;
    private final BashTaskAdapter daemons;
    private final Path directory;
    private final PrintWriter console;
    private final TaskHistory history;
    private final Map<String, TaskResult> interrupted = new ConcurrentHashMap<>();

    public TaskResult interrupted(String id) {
        return interrupted.get(id);
    }

    public TaskResult reuse(String id, TaskResult result) {
        if (result.outcome() != TaskOutcome.SUCCESS)
            throw new IllegalArgumentException("Cannot reuse " + id);
        registers.publish(id, result);
        return result;
    }

    public TaskRuntime(
            RegisterStore registers,
            BashShell shell,
            Path directory,
            PrintWriter console,
            TaskHistory history) {
        this.registers = registers;
        this.directory = directory.toAbsolutePath().normalize();
        this.console = console;
        this.history = history;
        bash = new BashExecutor(shell, console);
        daemons = new BashTaskAdapter(shell, directory, console, history);
    }

    public TaskResult execute(TaskDefinition task, TaskContext context) throws Exception {
        context.checkCancelled();
        var scope = registers.scope(task.id());
        try (var log = history == null ? TaskLog.discard() : history.openLog(task.id(), false)) {
            TaskResult result;
            if (task.loop() == null) {
                result = item(task, context, log, scope, null, 0);
            } else {
                var items = task.loop().items(scope);
                var results = new ArrayList<TaskResult>();
                var control = task.loopControl();
                for (int index = 0; index < items.size(); index++) {
                    try {
                        var itemScope = scope.forItem(items, index);
                        if (control != null && control.indexVar() != null) {
                            itemScope = itemScope.overlay(Map.of(control.indexVar(), index));
                        }
                        results.add(
                                item(task, context, log, itemScope, items.get(index), index + 1));
                    } catch (InterruptedException failure) {
                        results.add(
                                interrupted.getOrDefault(
                                        task.id(),
                                        TaskResult.attempt(
                                                TaskOutcome.CANCELLED, null, 0, items.get(index))));
                        interrupted.put(task.id(), TaskResult.aggregate(results));
                        throw failure;
                    } catch (Failure failure) {
                        results.add(failure.result());
                        throw new Failure(
                                failure.getMessage(), TaskResult.aggregate(results), failure);
                    }
                    if (control != null && !control.pause().isZero() && index + 1 < items.size()) {
                        try {
                            Thread.sleep(control.pause());
                        } catch (InterruptedException interrupted) {
                            TaskRuntime.this.interrupted.put(
                                    task.id(), TaskResult.aggregate(results));
                            throw interrupted;
                        }
                    }
                }
                result = TaskResult.aggregate(results);
            }
            context.checkCancelled();
            registers.publish(task.id(), result);
            return result;
        } catch (IllegalArgumentException error) {
            throw new Failure(
                    error.getMessage(),
                    TaskResult.attempt(TaskOutcome.FAILED, null, 0, null),
                    error);
        } catch (IOException error) {
            context.failRun(error);
            throw error;
        }
    }

    private TaskResult item(
            TaskDefinition task,
            TaskContext context,
            TaskLog log,
            VariableScope scope,
            Object item,
            int index)
            throws Exception {
        int count = 0;
        try {
            context.checkCancelled();
            if (task.when() != null && !task.when().test(scope)) {
                return TaskResult.skipped(item, TaskResult.SkipReason.CONDITION_FALSE);
            }
            var name = task.name().text(scope);
            if (task.loopControl() != null && task.loopControl().label() != null) {
                name = task.loopControl().label().text(scope);
                console.println("[" + task.id() + "] " + name);
                console.flush();
            }
            var argumentSkip = argumentSkip(task, scope);
            if (argumentSkip != null) {
                log.event("INFO", name + " skipped: " + argumentSkip);
                return TaskResult.skipped(item, TaskResult.SkipReason.ARGUMENT_SKIP);
            }
            while (true) {
                context.checkCancelled();
                count++;
                log.event("INFO", name + " item=" + index + " attempt=" + count);
                Attempt attempt;
                try {
                    attempt = action(task, context, scope, item, index, count, log);
                } catch (TimeoutException error) {
                    attempt =
                            new Attempt(
                                    TaskResult.attempt(TaskOutcome.FAILED, null, count, item),
                                    error.getMessage());
                } catch (BashExecutor.StartFailure error) {
                    attempt =
                            new Attempt(
                                    TaskResult.attempt(TaskOutcome.FAILED, null, count, item),
                                    error.getMessage());
                }
                context.checkCancelled();
                var result = attempt.result();
                boolean done =
                        task.until() == null ? !result.failed() : test(task.until(), scope, result);
                if (done || count == task.retries()) {
                    if (done && !result.failed()) return result;
                    String message =
                            !done && task.until() != null
                                    ? "until was not satisfied."
                                    : attempt.error();
                    throw new Failure(message, result.classified(true), null);
                }
                if (!task.delay().isZero()) {
                    log.event("INFO", "Retrying after " + task.delay());
                    Thread.sleep(task.delay());
                }
            }
        } catch (InterruptedException error) {
            interrupted.put(
                    task.id(), TaskResult.attempt(TaskOutcome.CANCELLED, null, count, item));
            throw error;
        } catch (IllegalArgumentException | TaskOutputs.Invalid error) {
            throw new Failure(
                    error.getMessage(),
                    TaskResult.attempt(TaskOutcome.FAILED, null, count, item),
                    error);
        }
    }

    private static boolean test(
            ExpressionEngine.Condition condition, VariableScope scope, TaskResult result)
            throws Failure {
        try {
            return condition.test(scope.forAttempt(result));
        } catch (IllegalArgumentException error) {
            throw new Failure(error.getMessage(), result.classified(true), error);
        }
    }

    private Attempt action(
            TaskDefinition task,
            TaskContext context,
            VariableScope scope,
            Object item,
            int index,
            int count,
            TaskLog log)
            throws IOException,
                    InterruptedException,
                    TimeoutException,
                    TaskOutputs.Invalid,
                    Failure {
        return switch (task.action()) {
            case TaskAction.Shell shell ->
                    shell(task.id(), shell, scope, item, index, count, log, task.noLog());
            case TaskAction.Command command ->
                    command(task.id(), command, scope, item, index, count, log, task.noLog());
            case TaskAction.Meta meta -> {
                if ("end_play".equals(meta.operation())) {
                    context.endPlay();
                    yield new Attempt(
                            TaskResult.attempt(TaskOutcome.SUCCESS, null, count, item), null);
                }
                if ("flush_handlers".equals(meta.operation()) || "noop".equals(meta.operation())) {
                    yield new Attempt(
                            TaskResult.attempt(TaskOutcome.SUCCESS, null, count, item), null);
                }
                throw new IllegalArgumentException(
                        "Unsupported meta operation: " + meta.operation());
            }
            case TaskAction.Debug debug -> {
                String message = debug.message().text(scope);
                if (!task.noLog()) {
                    log.transcript().write(message + "\n");
                    log.transcript().flush();
                    console.println("[" + task.id() + "] " + message);
                    console.flush();
                }
                yield new Attempt(TaskResult.attempt(TaskOutcome.SUCCESS, null, count, item), null);
            }
            case TaskAction.Assert assertion -> {
                var passed = assertion.that().test(scope);
                String error =
                        passed
                                ? null
                                : task.noLog()
                                        ? "Assertion failed (no_log)."
                                        : assertion.message() == null
                                                ? "Assertion failed."
                                                : assertion.message().text(scope);
                yield new Attempt(
                        TaskResult.attempt(
                                passed ? TaskOutcome.SUCCESS : TaskOutcome.FAILED,
                                null,
                                count,
                                item),
                        error);
            }
            case TaskAction.Fail fail ->
                    new Attempt(
                            TaskResult.attempt(TaskOutcome.FAILED, null, count, item),
                            task.noLog() ? "Task failed (no_log)." : fail.message().text(scope));
            case TaskAction.Daemon ignored ->
                    throw new IllegalArgumentException("Daemon requires lifecycle binding.");
        };
    }

    private Attempt shell(
            String id,
            TaskAction.Shell shell,
            VariableScope scope,
            Object item,
            int index,
            int count,
            TaskLog log,
            boolean noLog)
            throws IOException,
                    InterruptedException,
                    TimeoutException,
                    TaskOutputs.Invalid,
                    Failure {
        var env = environment(shell.environment(), scope);
        if (history != null && !env.isEmpty())
            history.inputDigest(id, BashTaskAdapter.inputDigest(env));
        Path cwd = workingDirectory(shell.chdir(), scope);
        var output = outputFile(id, index, count);
        try {
            var request =
                    new BashExecutor.Request(
                            id,
                            shell.script().text(scope),
                            cwd,
                            env,
                            shell.timeout(),
                            output,
                            shell.outputs(),
                            List.of(),
                            noLog);
            var raw = bash.execute(request, log, shell.failedWhen() == null);
            return result(raw, shell.failedWhen(), scope, item, count, noLog, "Bash");
        } finally {
            if (history == null) Files.deleteIfExists(output);
        }
    }

    private Attempt command(
            String id,
            TaskAction.Command command,
            VariableScope scope,
            Object item,
            int index,
            int count,
            TaskLog log,
            boolean noLog)
            throws IOException,
                    InterruptedException,
                    TimeoutException,
                    TaskOutputs.Invalid,
                    Failure {
        var env = environment(command.environment(), scope);
        if (history != null && !env.isEmpty())
            history.inputDigest(id, BashTaskAdapter.inputDigest(env));
        Path cwd = workingDirectory(command.chdir(), scope);
        var argv = new ArrayList<String>();
        if (!command.argv().isEmpty()) {
            command.argv().forEach(value -> argv.add(value.text(scope)));
        } else {
            argv.addAll(CommandLine.split(command.command().text(scope)));
        }
        var output = outputFile(id, index, count);
        try {
            var request =
                    new BashExecutor.Request(
                            id,
                            "",
                            cwd,
                            env,
                            command.timeout(),
                            output,
                            command.outputs(),
                            argv,
                            noLog);
            var raw = bash.execute(request, log, command.failedWhen() == null);
            return result(raw, command.failedWhen(), scope, item, count, noLog, "Command");
        } finally {
            if (history == null) Files.deleteIfExists(output);
        }
    }

    private Attempt result(
            BashResult raw,
            ExpressionEngine.Condition failedWhen,
            VariableScope scope,
            Object item,
            int count,
            boolean noLog,
            String kind)
            throws Failure {
        var result =
                new TaskResult(
                        raw.exitCode() == 0 ? TaskOutcome.SUCCESS : TaskOutcome.FAILED,
                        raw.exitCode(),
                        noLog ? "" : raw.stdout(),
                        noLog ? "" : raw.stderr(),
                        !noLog && raw.stdoutTruncated(),
                        !noLog && raw.stderrTruncated(),
                        count,
                        raw.outputs(),
                        item,
                        List.of(),
                        null);
        if (failedWhen != null) result = result.classified(test(failedWhen, scope, result));
        var error =
                failedWhen == null
                        ? kind + " exited with code " + raw.exitCode() + "."
                        : "failed_when was true.";
        return new Attempt(result, result.failed() ? error : null);
    }

    private static Map<String, String> environment(
            Map<String, Template> templates, VariableScope scope) {
        var env = new LinkedHashMap<String, String>();
        templates.forEach((key, template) -> env.put(key, template.text(scope)));
        return env;
    }

    private Path workingDirectory(Template chdir, VariableScope scope) {
        if (chdir == null) return directory;
        var relative = Path.of(chdir.text(scope));
        var cwd = directory.resolve(relative).normalize();
        if (relative.isAbsolute() || !cwd.startsWith(directory) || !Files.isDirectory(cwd)) {
            throw new IllegalArgumentException(
                    "args.chdir must be a workspace-relative directory.");
        }
        return cwd;
    }

    private Path outputFile(String id, int index, int count) throws IOException {
        return history == null
                ? Files.createTempFile("devpulse-output-", ".env")
                : Files.createDirectories(history.directory().resolve("outputs"))
                        .resolve(history.taskId(id) + "." + index + "." + count + ".env");
    }

    private String argumentSkip(TaskDefinition task, VariableScope scope) {
        Template creates;
        Template removes;
        Template chdir;
        if (task.action() instanceof TaskAction.Shell shell) {
            creates = shell.creates();
            removes = shell.removes();
            chdir = shell.chdir();
        } else if (task.action() instanceof TaskAction.Command command) {
            creates = command.creates();
            removes = command.removes();
            chdir = command.chdir();
        } else {
            return null;
        }
        if (creates == null && removes == null) return null;
        var cwd = workingDirectory(chdir, scope);
        if (creates != null && Files.exists(path(cwd, creates.text(scope)))) {
            return "creates path exists";
        }
        if (removes != null && !Files.exists(path(cwd, removes.text(scope)))) {
            return "removes path is absent";
        }
        return null;
    }

    private static Path path(Path cwd, String value) {
        var path = Path.of(value);
        return path.isAbsolute() ? path.normalize() : cwd.resolve(path).normalize();
    }

    public DagDaemon<TaskResult> daemon(TaskDefinition task, TaskAction.Daemon daemon) {
        return new DagDaemon<>() {
            @Override
            public Optional<TaskResult> completeWithoutStarting(TaskContext context) {
                if (task.when() == null || task.when().test(registers.scope(task.id())))
                    return Optional.empty();
                var skipped = TaskResult.skipped(null, TaskResult.SkipReason.CONDITION_FALSE);
                registers.publish(task.id(), skipped);
                return Optional.of(skipped);
            }

            @Override
            public Handle<TaskResult> start(TaskContext context) throws Exception {
                var scope = registers.scope(task.id());
                var config =
                        new BashTaskDefinition.Daemon(
                                daemon.ready().text(scope),
                                daemon.stop() == null ? null : daemon.stop().text(scope),
                                daemon.stopTimeout());
                var handle = daemons.daemon(daemon.run().text(scope), config).start(context);
                return new Handle<>() {
                    @Override
                    public TaskResult value() {
                        var result = TaskResult.attempt(TaskOutcome.SUCCESS, null, 1, null);
                        registers.publish(task.id(), result);
                        return result;
                    }

                    @Override
                    public Health check() throws Exception {
                        return handle.check();
                    }
                };
            }
        };
    }
}
