package io.github.devpulse.execution.workflow;

import com.typesafe.config.Config;
import com.typesafe.config.ConfigException;
import com.typesafe.config.ConfigList;
import com.typesafe.config.ConfigObject;
import com.typesafe.config.ConfigValue;
import io.github.devpulse.execution.YamlConfiguration;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** A single L2 workflow, retaining the original YAML and origins for planning diagnostics. */
public record WorkflowConfiguration(
        Path directory,
        Path file,
        String workflowId,
        String name,
        Map<String, Object> vars,
        List<TaskDefinition> tasks,
        Config source,
        String content) {

    public WorkflowConfiguration {
        vars = VariableScope.immutable(vars);
        tasks = List.copyOf(tasks);
    }

    public static WorkflowConfiguration load(Path directory, Path file) throws IOException {
        var path = directory.toAbsolutePath().resolve(file).normalize();
        if (!Files.isRegularFile(path)) {
            throw new IOException("Workflow not found: " + path);
        }
        return load(directory, path, YamlConfiguration.read(path));
    }

    public static WorkflowConfiguration load(Path directory, Path file, String content)
            throws IOException {
        var root = directory.toAbsolutePath().normalize();
        if (!Files.isDirectory(root)) {
            throw new IOException("Workspace directory does not exist: " + root);
        }
        var path = root.resolve(file).normalize();
        var leaf = path.getFileName();
        if (leaf == null || Files.isDirectory(path)) {
            throw new IOException("Expected a workflow file, not a directory: " + path);
        }
        var source = YamlConfiguration.load(path, content);
        var fields = new Fields(source.root(), "workflow");
        fields.only(Set.of("name", "vars", "tasks"));
        var id = id(path);
        var name = fields.has("name") ? fields.string("name") : id;
        var tasks = new ArrayList<TaskDefinition>();
        var ids = new HashSet<String>();
        for (var value : fields.list("tasks")) {
            var task = Fields.mapping(value, "tasks[" + tasks.size() + "]");
            var definition = TaskParser.parse(task);
            if (!ids.add(definition.id())) {
                throw task.invalid("id", "Duplicate task id: " + definition.id());
            }
            tasks.add(definition);
        }
        if (tasks.isEmpty()) {
            throw fields.invalid("tasks", "At least one task is required.");
        }
        return new WorkflowConfiguration(
                root, path, id, name, fields.variables(), tasks, source, content);
    }

    public WorkflowPlan plan() {
        return WorkflowPlan.create(this);
    }

    public static String id(Path file) {
        var filename = file.getFileName().toString();
        var dot = filename.lastIndexOf('.');
        return dot > 0 ? filename.substring(0, dot) : filename;
    }

    record Fields(ConfigObject values, String path) {
        static Fields mapping(ConfigValue value, String path) {
            if (value instanceof ConfigObject object) return new Fields(object, path);
            throw new ConfigException.BadValue(value.origin(), path, "Expected a mapping.");
        }

        boolean has(String key) {
            return values.containsKey(key);
        }

        void only(Set<String> allowed) {
            for (var key : values.keySet()) {
                if (!allowed.contains(key)) throw invalid(key, "Unknown field: " + key);
            }
        }

        ConfigValue required(String key) {
            if (!has(key)) throw invalid(key, "Required field is missing.");
            return values.get(key);
        }

        Fields object(String key) {
            return mapping(required(key), path + "." + key);
        }

        String string(String key) {
            if (required(key).unwrapped() instanceof String text && !text.isBlank()) return text;
            throw invalid(key, "Expected a nonblank string.");
        }

        ConfigList list(String key) {
            if (required(key) instanceof ConfigList list) return list;
            throw invalid(key, "Expected a list.");
        }

        Map<String, Object> variables() {
            if (!has("vars")) return Map.of();
            var vars = object("vars");
            for (var key : vars.values.keySet()) {
                vars.checkName(key, key);
            }
            return vars.values.unwrapped();
        }

        void checkName(String key, String name) {
            if (!ExpressionEngine.IDENTIFIER.matcher(name).matches()
                    || ExpressionEngine.KEYWORDS.contains(name)
                    || Set.of("item", "loop", "result").contains(name)) {
                throw invalid(key, "Invalid or reserved variable name: " + name);
            }
        }

        ConfigException.BadValue invalid(String key, String message) {
            var origin = has(key) ? values.get(key).origin() : values.origin();
            return new ConfigException.BadValue(origin, path + "." + key, message);
        }
    }
}
