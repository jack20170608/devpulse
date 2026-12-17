package io.github.devpulse.execution.workflow;

import com.typesafe.config.ConfigException;
import com.typesafe.config.ConfigList;
import io.github.devpulse.bash.TaskOutputs;
import io.github.devpulse.core.dag.DaemonOptions;
import io.github.devpulse.execution.workflow.ExpressionEngine.Condition;
import io.github.devpulse.execution.workflow.TaskDefinition.Loop;
import io.github.devpulse.execution.workflow.WorkflowConfiguration.Fields;
import java.time.Duration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

final class TaskParser {
    private static final Pattern TASK_ID = Pattern.compile("[a-z][a-z0-9_-]*");
    private static final Set<String> ACTIONS = Set.of("shell", "daemon", "debug", "assert", "fail");
    private static final Set<String> COMMON =
            Set.of("id", "name", "vars", "needs", "when", "register");
    private static final Set<String> BATCH = Set.of("loop", "retries", "delay", "until");
    private static final Set<String> SHELL =
            Set.of("environment", "args", "outputs", "timeout", "failed_when");
    private static final Map<String, String> LEGACY =
            Map.of(
                    "kind",
                    "choose an action key",
                    "spec",
                    "use shell or daemon",
                    "env",
                    "use environment",
                    "retry",
                    "use retries and delay");

    private TaskParser() {}

    static TaskDefinition parse(Fields task) {
        for (var key : task.values().keySet()) {
            if (LEGACY.containsKey(key)) {
                throw task.invalid(key, "Legacy field " + key + ": " + LEGACY.get(key) + ".");
            }
        }
        var id = task.string("id");
        if (!TASK_ID.matcher(id).matches()) throw task.invalid("id", "Must match " + TASK_ID);
        var actions = ACTIONS.stream().filter(task::has).toList();
        if (actions.size() != 1) {
            throw task.invalid(
                    "action", "Expected exactly one of shell, daemon, debug, assert, fail.");
        }
        var key = actions.getFirst();
        var allowed = new HashSet<>(COMMON);
        allowed.add(key);
        if (!key.equals("daemon")) allowed.addAll(BATCH);
        if (key.equals("shell")) allowed.addAll(SHELL);
        task.only(allowed);
        var action =
                switch (key) {
                    case "shell" -> shell(task);
                    case "daemon" -> daemon(task.object(key));
                    case "debug" -> new TaskAction.Debug(message(task, key));
                    case "fail" -> new TaskAction.Fail(message(task, key));
                    case "assert" -> {
                        var assertion = task.object(key);
                        assertion.only(Set.of("that", "msg"));
                        assertion.required("that");
                        yield new TaskAction.Assert(
                                condition(assertion, "that"), template(assertion, "msg"));
                    }
                    default -> throw new IllegalStateException(key);
                };
        String register = null;
        if (task.has("register")) {
            register = task.string("register");
            task.checkName("register", register);
        }
        int retries = 1;
        if (task.has("retries")) {
            if (!(task.required("retries").unwrapped() instanceof Integer count)
                    || count < 1
                    || count > 10) {
                throw task.invalid("retries", "Expected an integer from 1 to 10.");
            }
            retries = count;
        }
        return new TaskDefinition(
                id,
                task.has("name") ? template(task, "name") : new Template(id),
                names(task, "needs", TASK_ID),
                task.variables(),
                action,
                condition(task, "when"),
                register,
                loop(task),
                retries,
                duration(task, "delay", Duration.ZERO),
                condition(task, "until"));
    }

    private static TaskAction.Shell shell(Fields task) {
        Template chdir = null;
        if (task.has("args")) {
            var args = task.object("args");
            args.only(Set.of("chdir"));
            chdir = template(args, "chdir");
        }
        var environment = new LinkedHashMap<String, Template>();
        if (task.has("environment")) {
            var env = task.object("environment");
            for (var entry : env.values().entrySet()) {
                var key = entry.getKey();
                if (!ExpressionEngine.IDENTIFIER.matcher(key).matches()
                        || key.startsWith("DEVPULSE_")
                        || key.equals("BASH_ENV")
                        || key.equals("ENV")
                        || key.startsWith("BASH_FUNC_")) {
                    throw env.invalid(key, "Invalid or reserved environment name: " + key);
                }
                var value = entry.getValue().unwrapped();
                if (!(value instanceof String
                        || value instanceof Boolean
                        || value instanceof Number)) {
                    throw env.invalid(key, "Expected a scalar environment value.");
                }
                if (value.toString().contains("${needs.")) {
                    throw env.invalid(
                            key,
                            "Use {{ registerName.outputs.key }} instead of a legacy needs reference.");
                }
                if (value.toString().contains("${params.")) {
                    throw env.invalid(key, "Run parameters are not supported yet.");
                }
                environment.put(key, template(env, key, value.toString()));
            }
        }
        var outputs = names(task, "outputs", TaskOutputs.KEY);
        if (outputs.size() > TaskOutputs.MAX_KEYS
                || outputs.stream().anyMatch(name -> name.length() > TaskOutputs.MAX_KEY_LENGTH)) {
            throw task.invalid("outputs", "Too many outputs or output key too long.");
        }
        return new TaskAction.Shell(
                template(task, "shell"),
                environment,
                chdir,
                outputs,
                duration(task, "timeout", null),
                condition(task, "failed_when"));
    }

    private static TaskAction.Daemon daemon(Fields daemon) {
        daemon.only(Set.of("run", "ready", "stop", "stopTimeout"));
        var ready = daemon.object("ready");
        ready.only(Set.of("cmd", "timeout", "interval", "checkTimeout"));
        var defaults = DaemonOptions.DEFAULT;
        var options =
                new DaemonOptions(
                        duration(ready, "timeout", defaults.readyTimeout()),
                        duration(ready, "interval", defaults.checkInterval()),
                        duration(ready, "checkTimeout", defaults.checkTimeout()));
        return new TaskAction.Daemon(
                template(daemon, "run", daemon.string("run")),
                template(ready, "cmd", ready.string("cmd")),
                options,
                template(daemon, "stop"),
                duration(daemon, "stopTimeout", Duration.ofSeconds(5)));
    }

    private static List<String> names(Fields task, String field, Pattern pattern) {
        if (!task.has(field)) return List.of();
        var names = new LinkedHashSet<String>();
        for (var value : task.list(field)) {
            if (!(value.unwrapped() instanceof String name)
                    || !pattern.matcher(name).matches()
                    || !names.add(name)) {
                throw new ConfigException.BadValue(
                        value.origin(),
                        task.path() + "." + field,
                        "Expected unique names matching " + pattern);
            }
        }
        return List.copyOf(names);
    }

    private static Duration duration(Fields fields, String key, Duration fallback) {
        if (!fields.has(key)) return fallback;
        fields.string(key);
        try {
            var duration = fields.values().toConfig().getDuration(key);
            if (duration.toNanos() > 0 || key.equals("delay") && duration.isZero()) return duration;
        } catch (ArithmeticException | ConfigException exception) {
            throw fields.invalid(key, "Invalid or oversized duration.");
        }
        throw fields.invalid(
                key,
                key.equals("delay")
                        ? "Delay cannot be negative."
                        : "Expected a positive duration.");
    }

    private static Loop loop(Fields task) {
        if (!task.has("loop")) return null;
        if (task.required("loop") instanceof ConfigList list)
            return new Loop.Literal(list.unwrapped());
        var reference = template(task, "loop");
        if (!reference.wholeReference())
            throw task.invalid("loop", "Expected a list or whole-value reference.");
        return new Loop.Reference(reference);
    }

    private static Template message(Fields task, String key) {
        if (task.required(key).unwrapped() instanceof String) return template(task, key);
        var fields = task.object(key);
        fields.only(Set.of("msg"));
        return template(fields, "msg", fields.string("msg"));
    }

    private static Template template(Fields fields, String key) {
        return fields.has(key) ? template(fields, key, fields.string(key)) : null;
    }

    private static Template template(Fields fields, String key, String text) {
        try {
            return new Template(text);
        } catch (IllegalArgumentException exception) {
            throw fields.invalid(key, exception.getMessage());
        }
    }

    private static Condition condition(Fields fields, String key) {
        if (!fields.has(key)) return null;
        var value = fields.required(key).unwrapped();
        var text = value instanceof Boolean ? value.toString() : fields.string(key);
        if (key.equals("failed_when") && text.strip().equals("false")) {
            throw fields.invalid(key, "Use an explicit failure condition instead of false.");
        }
        try {
            return ExpressionEngine.compile(text);
        } catch (IllegalArgumentException exception) {
            // Invalid conditions fail the task when evaluated, not unrelated branches at load time.
            var message = fields.invalid(key, exception.getMessage()).getMessage();
            return new Condition(
                    text,
                    Set.of(),
                    scope -> {
                        throw new IllegalArgumentException(message);
                    });
        }
    }
}
