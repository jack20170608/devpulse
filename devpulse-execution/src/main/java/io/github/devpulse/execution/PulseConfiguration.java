package io.github.devpulse.execution;

import com.typesafe.config.Config;
import com.typesafe.config.ConfigException;
import com.typesafe.config.ConfigUtil;
import com.typesafe.config.ConfigValueType;
import io.github.devpulse.core.dag.DaemonOptions;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * One workflow file in the L2 workflow language: a single YAML mapping document with a name,
 * workflow variables and a task list.
 */
public record PulseConfiguration(
        Path directory,
        Path file,
        String workflowId,
        String name,
        Map<String, Object> vars,
        List<WorkflowTask> tasks,
        Map<String, DaemonOptions> daemonOptions,
        Config source,
        String content) {

    private static final Pattern TASK_ID = Pattern.compile("[a-z][a-z0-9_-]*");
    private static final Pattern VARIABLE = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");
    private static final Pattern OUTPUT_KEY = Pattern.compile("[a-z][a-z0-9_]*");
    private static final List<String> TOP_LEVEL = List.of("name", "vars", "tasks");
    private static final List<String> TASK_FIELDS =
            List.of(
                    "id",
                    "name",
                    "needs",
                    "vars",
                    "shell",
                    "daemon",
                    "debug",
                    "assert",
                    "fail",
                    "environment",
                    "args",
                    "outputs",
                    "register",
                    "loop",
                    "retries",
                    "delay",
                    "until",
                    "failed_when",
                    "timeout",
                    "when");
    private static final List<String> ACTION_FIELDS =
            List.of("shell", "daemon", "debug", "assert", "fail");
    private static final List<String> DAEMON_FIELDS = List.of("run", "ready", "stop", "stopTimeout");
    private static final List<String> READY_FIELDS =
            List.of("cmd", "timeout", "interval", "checkTimeout");
    private static final List<String> ARG_FIELDS = List.of("chdir");
    private static final List<String> RESERVED_VARS = List.of("item", "loop", "result");
    private static final List<String> RESERVED_ENV =
            List.of("BASH_ENV", "ENV", "DEVPULSE_OUTPUT");
    private static final Duration DEFAULT_STOP_TIMEOUT = Duration.ofSeconds(5);

    public PulseConfiguration {
        vars = vars == null ? Map.of() : java.util.Collections.unmodifiableMap(new LinkedHashMap<>(vars));
        tasks = List.copyOf(tasks);
        daemonOptions = Map.copyOf(daemonOptions);
    }

    public static PulseConfiguration load(Path directory, Path file) throws IOException {
        var root = directory.toAbsolutePath().normalize();
        var workflow = file.isAbsolute() ? file.normalize() : root.resolve(file).normalize();
        if (!Files.isDirectory(root)) {
            throw new IOException("Workspace directory does not exist: " + root);
        }
        if (!Files.isRegularFile(workflow)) {
            throw new IOException(
                    "Workflow not found: "
                            + workflow
                            + ". Run devpulse workflow create <name> first.");
        }
        return load(root, workflow, YamlConfiguration.read(workflow));
    }

    public static PulseConfiguration load(Path directory, Path file, String content)
            throws IOException {
        var root = directory.toAbsolutePath().normalize();
        var workflow = file.isAbsolute() ? file.normalize() : root.resolve(file).normalize();
        if (!Files.isDirectory(root)) {
            throw new IOException("Workspace directory does not exist: " + root);
        }
        var config = YamlConfiguration.load(workflow, content);
        if (config.isEmpty()) {
            throw invalid(config, "tasks", "A workflow must contain at least one task.");
        }
        rejectUnknown(config, TOP_LEVEL);
        if (config.hasPathOrNull("name")) {
            requireType(config, "name", ConfigValueType.STRING);
            validateTemplate(config.getString("name"), config, "name");
        }
        requireType(config, "tasks", ConfigValueType.LIST);
        var vars = parseVars(config, "vars");
        var id = id(workflow);
        var tasks = new ArrayList<WorkflowTask>();
        var daemonOptions = new LinkedHashMap<String, DaemonOptions>();
        var seen = new LinkedHashSet<String>();
        var registers = new LinkedHashSet<String>();
        var list = config.getList("tasks");
        for (var index = 0; index < list.size(); index++) {
            var item = list.get(index);
            if (item.valueType() != ConfigValueType.OBJECT) {
                throw new ConfigException.BadValue(item.origin(), "tasks", "Must be an object.");
            }
            var task = ((com.typesafe.config.ConfigObject) item).toConfig();
            requireType(task, "id", ConfigValueType.STRING);
            var taskId = task.getString("id");
            if (!TASK_ID.matcher(taskId).matches()) {
                throw invalid(task, "id", "Must match [a-z][a-z0-9_-]*");
            }
            if (!seen.add(taskId)) {
                throw invalid(task, "id", "Duplicate task id: " + taskId);
            }
            rejectUnknown(task, TASK_FIELDS);
            var actionCount = ACTION_FIELDS.stream().filter(task::hasPathOrNull).count();
            if (actionCount != 1) {
                throw invalid(task, "shell", "A task must declare exactly one action.");
            }
            var name =
                    task.hasPathOrNull("name")
                            ? nonBlankString(task, "name")
                            : taskId;
            validateTemplate(name, task, "name");
            var action = parseAction(task);
            var daemon = action instanceof TaskAction.Daemon daemonAction;
            if (daemon) {
                for (var field :
                        List.of(
                                "environment",
                                "outputs",
                                "retries",
                                "delay",
                                "until",
                                "failed_when",
                                "timeout",
                                "when",
                                "loop",
                                "register")) {
                    if (task.hasPathOrNull(field)) {
                        throw invalid(task, field, "Daemon tasks do not support this field.");
                    }
                }
                daemonOptions.put(taskId, ((TaskAction.Daemon) action).options());
            }
            var needs = task.hasPathOrNull("needs") ? stringList(task, "needs") : List.<String>of();
            for (var dependency : needs) {
                if (!TASK_ID.matcher(dependency).matches()) {
                    throw invalid(task, "needs", "Invalid task id: " + dependency);
                }
            }
            var taskVars = parseVars(task, "vars");
            var environment = parseEnvironment(task);
            var outputs = parseOutputs(task);
            var chdir = parseChdir(task);
            var register = parseRegister(task, registers);
            var when = parseExpressionField(task, "when");
            var until = parseExpressionField(task, "until");
            var failedWhen = parseExpressionField(task, "failed_when");
            var retries = parseRetries(task);
            var delay = parseDelay(task);
            var timeout = parseTimeout(task);
            var loop = parseLoop(task);
            if (daemon && loop != null) {
                throw invalid(task, "loop", "Daemon tasks do not support loop.");
            }
            tasks.add(
                    new WorkflowTask(
                            taskId,
                            name,
                            needs,
                            taskVars,
                            action,
                            outputs,
                            environment,
                            chdir,
                            register,
                            when,
                            loop,
                            retries,
                            delay,
                            until,
                            failedWhen,
                            timeout));
        }
        var name = config.hasPathOrNull("name") ? config.getString("name") : id;
        return new PulseConfiguration(
                root, workflow, id, name, vars, tasks, daemonOptions, config, content);
    }

    public PulsePlan plan() throws IOException {
        try {
            return PulsePlan.create(tasks, daemonOptions, vars);
        } catch (PlanningException exception) {
            var section =
                    switch (exception.scope()) {
                        case WORKFLOW -> source;
                        case TASK ->
                                source.getList("tasks").stream()
                                        .map(value ->
                                                ((com.typesafe.config.ConfigObject) value)
                                                        .toConfig())
                                        .filter(task ->
                                                task.getString("id").equals(exception.name()))
                                        .findFirst()
                                        .orElse(source);
                        case PIPELINE, TARGET -> source;
                    };
            var origin =
                    section.hasPathOrNull(exception.field())
                            ? section.getValue(exception.field()).origin()
                            : section.root().origin();
            throw new ConfigException.BadValue(origin, exception.field(), exception.getMessage());
        }
    }

    public static String id(Path file) {
        var name = file.getFileName().toString();
        var dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static TaskAction parseAction(Config task) {
        if (task.hasPathOrNull("shell")) {
            var command = nonBlankString(task, "shell");
            validateTemplate(command, task, "shell");
            return new TaskAction.Shell(command);
        }
        if (task.hasPathOrNull("daemon")) {
            requireType(task, "daemon", ConfigValueType.OBJECT);
            var daemon = task.getConfig("daemon");
            rejectUnknown(daemon, DAEMON_FIELDS);
            var run = nonBlankString(daemon, "run");
            validateTemplate(run, daemon, "run");
            requireType(daemon, "ready", ConfigValueType.OBJECT);
            var ready = daemon.getConfig("ready");
            rejectUnknown(ready, READY_FIELDS);
            var cmd = nonBlankString(ready, "cmd");
            validateTemplate(cmd, ready, "cmd");
            var stop = daemon.hasPathOrNull("stop") ? nonBlankString(daemon, "stop") : null;
            if (stop != null) {
                validateTemplate(stop, daemon, "stop");
            }
            var spec =
                    new TaskAction.DaemonSpec(
                            cmd,
                            positiveDuration(ready, "timeout", DaemonOptions.DEFAULT.readyTimeout()),
                            positiveDuration(
                                    ready, "interval", DaemonOptions.DEFAULT.checkInterval()),
                            positiveDuration(
                                    ready,
                                    "checkTimeout",
                                    DaemonOptions.DEFAULT.checkTimeout()),
                            stop,
                            positiveDuration(daemon, "stopTimeout", DEFAULT_STOP_TIMEOUT));
            return new TaskAction.Daemon(run, spec);
        }
        if (task.hasPathOrNull("debug")) {
            var msg = messageValue(task, "debug");
            validateTemplate(msg, task, "debug");
            return new TaskAction.Debug(msg);
        }
        if (task.hasPathOrNull("assert")) {
            requireType(task, "assert", ConfigValueType.OBJECT);
            var assertion = task.getConfig("assert");
            rejectUnknown(assertion, List.of("that", "msg"));
            requireType(assertion, "that", ConfigValueType.STRING);
            var that = nonBlankString(assertion, "that");
            validateExpression(that, assertion, "that");
            var msg = assertion.hasPathOrNull("msg") ? nonBlankString(assertion, "msg") : "";
            validateTemplate(msg, assertion, "msg");
            return new TaskAction.Assert(that, msg);
        }
        var msg = messageValue(task, "fail");
        validateTemplate(msg, task, "fail");
        return new TaskAction.Fail(msg);
    }

    private static String messageValue(Config task, String field) {
        var value = task.getValue(field);
        if (value.valueType() == ConfigValueType.STRING) {
            return task.getString(field);
        }
        if (value.valueType() == ConfigValueType.OBJECT) {
            var config = task.getConfig(field);
            rejectUnknown(config, List.of("msg"));
            return nonBlankString(config, "msg");
        }
        throw invalid(task, field, "Expected a string or an object with msg.");
    }

    private static Map<String, Object> parseVars(Config owner, String path) {
        if (!owner.hasPathOrNull(path)) {
            return Map.of();
        }
        requireType(owner, path, ConfigValueType.OBJECT);
        @SuppressWarnings("unchecked")
        var raw = (Map<String, Object>) owner.getObject(path).unwrapped();
        var result = new LinkedHashMap<String, Object>();
        for (var entry : raw.entrySet()) {
            var key = entry.getKey();
            if (!VARIABLE.matcher(key).matches()) {
                throw invalid(owner, path + "." + key, "Invalid variable name.");
            }
            if (RESERVED_VARS.contains(key)) {
                throw invalid(owner, path + "." + key, "Reserved variable name.");
            }
            validateValueTemplates(entry.getValue(), owner, path + "." + key);
            result.put(key, entry.getValue());
        }
        return result;
    }

    private static Map<String, String> parseEnvironment(Config task) {
        if (!task.hasPathOrNull("environment")) {
            return Map.of();
        }
        requireType(task, "environment", ConfigValueType.OBJECT);
        @SuppressWarnings("unchecked")
        var raw = (Map<String, Object>) task.getObject("environment").unwrapped();
        var result = new LinkedHashMap<String, String>();
        for (var entry : raw.entrySet()) {
            var key = entry.getKey();
            if (!VARIABLE.matcher(key).matches()) {
                throw invalid(task, "environment." + key, "Invalid environment name.");
            }
            if (key.startsWith("DEVPULSE_")
                    || key.startsWith("BASH_FUNC_")
                    || RESERVED_ENV.contains(key)) {
                throw invalid(task, "environment." + key, "Reserved environment name.");
            }
            if (entry.getValue() == null
                    || entry.getValue() instanceof Map<?, ?>
                    || entry.getValue() instanceof List<?>) {
                throw invalid(task, "environment." + key, "Must be a scalar value.");
            }
            var value = String.valueOf(entry.getValue());
            validateTemplate(value, task, "environment." + key);
            result.put(key, value);
        }
        return result;
    }

    private static List<String> parseOutputs(Config task) {
        if (!task.hasPathOrNull("outputs")) {
            return List.of();
        }
        var list = stringList(task, "outputs");
        if (list.size() > 32) {
            throw invalid(task, "outputs", "At most 32 outputs are supported.");
        }
        var seen = new LinkedHashSet<String>();
        for (var key : list) {
            if (!OUTPUT_KEY.matcher(key).matches()
                    || key.length() > 64
                    || !seen.add(key)) {
                throw invalid(task, "outputs", "Invalid or duplicate output key: " + key);
            }
        }
        return list;
    }

    private static String parseChdir(Config task) {
        if (!task.hasPathOrNull("args")) {
            return null;
        }
        requireType(task, "args", ConfigValueType.OBJECT);
        var args = task.getConfig("args");
        rejectUnknown(args, ARG_FIELDS);
        if (!args.hasPathOrNull("chdir")) {
            return null;
        }
        var value = nonBlankString(args, "chdir");
        validateTemplate(value, args, "chdir");
        return value;
    }

    private static String parseRegister(Config task, LinkedHashSet<String> registers) {
        if (!task.hasPathOrNull("register")) {
            return null;
        }
        var register = nonBlankString(task, "register");
        if (!VARIABLE.matcher(register).matches()
                || RESERVED_VARS.contains(register)
                || !registers.add(register)) {
            throw invalid(task, "register", "Invalid or duplicate register name: " + register);
        }
        return register;
    }

    private static String parseExpressionField(Config task, String field) {
        if (!task.hasPathOrNull(field)) {
            return null;
        }
        var value = nonBlankString(task, field);
        validateExpression(value, task, field);
        return value;
    }

    private static int parseRetries(Config task) {
        if (!task.hasPathOrNull("retries")) {
            return 1;
        }
        requireType(task, "retries", ConfigValueType.NUMBER);
        var value = task.getInt("retries");
        if (value < 1 || value > 10) {
            throw invalid(task, "retries", "Must be between 1 and 10.");
        }
        return value;
    }

    private static Duration parseDelay(Config task) {
        if (!task.hasPathOrNull("delay")) {
            return Duration.ZERO;
        }
        requireType(task, "delay", ConfigValueType.STRING);
        var value = task.getDuration("delay");
        if (value.isNegative()) {
            throw invalid(task, "delay", "Must not be negative.");
        }
        return value;
    }

    private static Duration parseTimeout(Config task) {
        if (!task.hasPathOrNull("timeout")) {
            return null;
        }
        requireType(task, "timeout", ConfigValueType.STRING);
        var value = task.getDuration("timeout");
        if (value.toNanos() <= 0) {
            throw invalid(task, "timeout", "Must be a positive duration.");
        }
        return value;
    }

    private static Object parseLoop(Config task) {
        if (!task.hasPathOrNull("loop")) {
            return null;
        }
        var value = task.getValue("loop");
        var raw = value.unwrapped();
        if (raw instanceof String text) {
            validateTemplate(text, task, "loop");
            return raw;
        }
        if (raw instanceof List<?> list) {
            validateValueTemplates(list, task, "loop");
            return raw;
        }
        throw invalid(task, "loop", "loop must be a list or a template expression.");
    }

    private static Duration positiveDuration(Config config, String path, Duration fallback) {
        if (!config.hasPathOrNull(path)) {
            return fallback;
        }
        requireType(config, path, ConfigValueType.STRING);
        var value = config.getDuration(path);
        try {
            if (value.toNanos() <= 0) {
                throw invalid(config, path, "Must be a positive duration.");
            }
        } catch (ArithmeticException exception) {
            throw invalid(config, path, "Duration is too large.");
        }
        return value;
    }

    private static void validateExpression(String value, Config config, String path) {
        try {
            ExpressionEngine.validateExpression(value);
        } catch (ExpressionEngine.ExpressionException exception) {
            throw invalid(config, path, exception.getMessage());
        }
    }

    private static void validateTemplate(String value, Config config, String path) {
        try {
            ExpressionEngine.validateTemplate(value);
        } catch (ExpressionEngine.ExpressionException exception) {
            throw invalid(config, path, exception.getMessage());
        }
    }

    private static void validateValueTemplates(Object value, Config config, String path) {
        if (value instanceof String text) {
            validateTemplate(text, config, path);
        } else if (value instanceof Map<?, ?> map) {
            for (var entry : map.entrySet()) {
                validateValueTemplates(entry.getValue(), config, path + "." + entry.getKey());
            }
        } else if (value instanceof List<?> list) {
            for (var item : list) {
                validateValueTemplates(item, config, path);
            }
        }
    }

    private static String nonBlankString(Config config, String path) {
        requireType(config, path, ConfigValueType.STRING);
        var value = config.getString(path);
        if (value.isBlank()) {
            throw invalid(config, path, "Must not be blank.");
        }
        return value;
    }

    private static List<String> stringList(Config config, String path) {
        requireType(config, path, ConfigValueType.LIST);
        var result = new java.util.ArrayList<String>();
        for (var value : config.getList(path)) {
            if (value.valueType() != ConfigValueType.STRING
                    || ((String) value.unwrapped()).isBlank()) {
                throw new ConfigException.BadValue(
                        value.origin(), path, "Must contain nonblank strings only.");
            }
            result.add((String) value.unwrapped());
        }
        return List.copyOf(result);
    }

    static Duration duration(Config config, String path, Duration fallback) {
        if (!config.hasPathOrNull(path)) {
            return fallback;
        }
        requireType(config, path, ConfigValueType.STRING);
        var value = config.getDuration(path);
        try {
            if (value.toNanos() < 0) {
                throw invalid(config, path, "Must not be negative.");
            }
        } catch (ArithmeticException exception) {
            throw invalid(config, path, "Duration is too large.");
        }
        return value;
    }

    static void requireType(Config config, String path, ConfigValueType expected) {
        if (!config.hasPathOrNull(path)) {
            throw invalid(config, path, "Required field is missing.");
        }
        var value = config.getValue(path);
        if (value.valueType() != expected) {
            throw invalid(config, path, "Expected " + expected + ".");
        }
    }

    static void rejectUnknown(Config config, List<String> allowed) {
        for (var key : config.root().keySet()) {
            if (!allowed.contains(key)) {
                throw invalid(config, ConfigUtil.quoteString(key), "Unknown field: " + key);
            }
        }
    }

    static ConfigException.BadValue invalid(Config config, String path, String message) {
        var origin =
                config.hasPathOrNull(path)
                        ? config.getValue(path).origin()
                        : config.root().origin();
        return new ConfigException.BadValue(origin, path, message);
    }
}
