package io.github.devpulse.execution;

import com.typesafe.config.Config;
import com.typesafe.config.ConfigException;
import com.typesafe.config.ConfigValue;
import com.typesafe.config.ConfigValueType;
import io.github.devpulse.bash.TaskInput;
import io.github.devpulse.bash.TaskOutputs;
import io.github.devpulse.core.dag.TaskOptions;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Parses the platform-level task fields: declared outputs, environment inputs, retry and timeout.
 *
 * <p>These sit beside {@code spec} rather than inside it because they mean the same for every task
 * kind. An input is either a literal or a whole-value reference to a dependency's output; a literal
 * containing a dollar-brace sequence is rejected so the syntax stays free for interpolation later.
 */
final class TaskFields {
    static final int MAX_ATTEMPTS = 10;
    private static final Pattern VARIABLE = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");
    private static final Pattern OUTPUT_REFERENCE =
            Pattern.compile("\\$\\{needs\\.([a-z][a-z0-9_-]*)\\.outputs\\.([a-z][a-z0-9_]*)}");
    private static final List<String> RETRY_FIELDS = List.of("attempts", "delay");
    private static final List<String> NOT_ON_DAEMONS =
            List.of("outputs", "env", "retry", "timeout");

    private TaskFields() {}

    static void rejectOnDaemon(Config task) {
        for (var field : NOT_ON_DAEMONS) {
            if (task.hasPathOrNull(field)) {
                throw PulseConfiguration.invalid(
                        task, field, "Daemon tasks do not support this field.");
            }
        }
    }

    static List<String> outputs(Config task) {
        if (!task.hasPathOrNull("outputs")) {
            return List.of();
        }
        PulseConfiguration.requireType(task, "outputs", ConfigValueType.LIST);
        var outputs = new ArrayList<String>();
        for (var value : task.getList("outputs")) {
            if (value.valueType() != ConfigValueType.STRING
                    || !TaskOutputs.KEY.matcher((String) value.unwrapped()).matches()) {
                throw bad(value, "outputs", "Must match " + TaskOutputs.KEY.pattern());
            }
            var key = (String) value.unwrapped();
            if (key.length() > TaskOutputs.MAX_KEY_LENGTH) {
                throw bad(
                        value,
                        "outputs",
                        "At most " + TaskOutputs.MAX_KEY_LENGTH + " characters per output key.");
            }
            if (outputs.contains(key)) {
                throw bad(value, "outputs", "Duplicate output: " + key);
            }
            outputs.add(key);
        }
        if (outputs.size() > TaskOutputs.MAX_KEYS) {
            throw PulseConfiguration.invalid(
                    task, "outputs", "At most " + TaskOutputs.MAX_KEYS + " outputs are allowed.");
        }
        return outputs;
    }

    static Map<String, TaskInput> inputs(Config task) {
        if (!task.hasPathOrNull("env")) {
            return Map.of();
        }
        PulseConfiguration.requireType(task, "env", ConfigValueType.OBJECT);
        var inputs = new LinkedHashMap<String, TaskInput>();
        for (var entry : task.getObject("env").entrySet()) {
            var name = entry.getKey();
            var value = entry.getValue();
            if (!VARIABLE.matcher(name).matches()) {
                throw bad(value, "env", "Variable name must match " + VARIABLE.pattern());
            }
            if (reserved(name)) {
                throw bad(value, "env", "Reserved variable name: " + name);
            }
            inputs.put(name, input(name, value));
        }
        return inputs;
    }

    static TaskOptions options(Config task) {
        var attempts = 1;
        var delay = Duration.ZERO;
        if (task.hasPathOrNull("retry")) {
            PulseConfiguration.requireType(task, "retry", ConfigValueType.OBJECT);
            var retry = task.getConfig("retry");
            PulseConfiguration.rejectUnknown(retry, "retry", RETRY_FIELDS);
            if (retry.hasPathOrNull("attempts")) {
                PulseConfiguration.requireType(retry, "attempts", ConfigValueType.NUMBER);
                if (!(retry.getValue("attempts").unwrapped() instanceof Integer count)
                        || count < 1
                        || count > MAX_ATTEMPTS) {
                    throw PulseConfiguration.invalid(
                            retry,
                            "attempts",
                            "Must be an integer from 1 to " + MAX_ATTEMPTS + ".");
                }
                attempts = count;
            }
            delay = PulseConfiguration.duration(retry, "delay", Duration.ZERO);
        }
        return new TaskOptions(attempts, delay, PulseConfiguration.duration(task, "timeout", null));
    }

    private static TaskInput input(String name, ConfigValue value) {
        var text =
                switch (value.valueType()) {
                    case STRING, NUMBER, BOOLEAN -> String.valueOf(value.unwrapped());
                    default -> throw bad(value, "env", name + " must be a scalar value.");
                };
        var reference = OUTPUT_REFERENCE.matcher(text);
        if (reference.matches()) {
            return new TaskInput.OutputRef(reference.group(1), reference.group(2));
        }
        if (text.startsWith("${params.")) {
            throw bad(value, "env", name + ": run parameters are not supported yet.");
        }
        if (text.contains("${")) {
            throw bad(
                    value,
                    "env",
                    name
                            + ": only a whole-value reference of the form"
                            + " ${needs.<task>.outputs.<key>} is supported.");
        }
        return new TaskInput.Literal(text);
    }

    private static boolean reserved(String name) {
        return name.startsWith("DEVPULSE_")
                || name.equals("BASH_ENV")
                || name.equals("ENV")
                || name.startsWith("BASH_FUNC_");
    }

    private static ConfigException.BadValue bad(ConfigValue value, String path, String message) {
        return new ConfigException.BadValue(value.origin(), path, message);
    }
}
