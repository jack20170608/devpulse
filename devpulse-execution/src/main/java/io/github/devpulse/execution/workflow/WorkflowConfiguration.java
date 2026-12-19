package io.github.devpulse.execution.workflow;

import com.typesafe.config.Config;
import com.typesafe.config.ConfigException;
import com.typesafe.config.ConfigList;
import com.typesafe.config.ConfigObject;
import com.typesafe.config.ConfigValue;
import com.typesafe.config.ConfigValueFactory;
import io.github.devpulse.execution.YamlConfiguration;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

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

    private static final int MAX_INCLUDE_DEPTH = 32;
    private static final Pattern ROLE = Pattern.compile("[a-z][a-z0-9_-]*");
    private static final Set<String> TOP_LEVEL = Set.of("name", "vars", "tasks", "roles");
    private static final Set<String> INCLUDED_TOP_LEVEL = Set.of("name", "vars", "tasks");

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
        fields.only(TOP_LEVEL);
        var documentVars = fields.variables();
        var tasks = new ArrayList<TaskDefinition>();
        var taskSources = new ArrayList<ConfigValue>();
        var ids = new HashSet<String>();
        var stack = new LinkedHashSet<Path>();
        stack.add(identity(path));
        appendRoles(root, fields, documentVars, tasks, taskSources, stack, new HashSet<>());
        appendTasks(
                root,
                path,
                fields,
                documentVars,
                List.of(),
                Map.of(),
                tasks,
                taskSources,
                stack,
                new HashSet<>());
        for (var task : tasks) {
            if (!ids.add(task.id()))
                throw fields.invalid("tasks", "Duplicate task id: " + task.id());
        }
        if (tasks.isEmpty()) throw fields.invalid("tasks", "At least one task is required.");
        var flattened = source.withValue("tasks", ConfigValueFactory.fromIterable(taskSources));
        return new WorkflowConfiguration(
                root,
                path,
                id(path),
                fields.has("name") ? fields.string("name") : id(path),
                documentVars,
                tasks,
                flattened,
                content);
    }

    public WorkflowPlan plan() {
        return WorkflowPlan.create(this);
    }

    public static String id(Path file) {
        var filename = file.getFileName().toString();
        var dot = filename.lastIndexOf('.');
        return dot > 0 ? filename.substring(0, dot) : filename;
    }

    private static void appendRoles(
            Path root,
            Fields fields,
            Map<String, Object> workflowVars,
            List<TaskDefinition> tasks,
            List<ConfigValue> taskSources,
            Set<Path> stack,
            Set<String> usedRoles)
            throws IOException {
        if (!fields.has("roles")) return;
        for (var value : fields.list("roles")) {
            var spec = roleSpec(value, "roles[" + usedRoles.size() + "]");
            if (!usedRoles.add(spec.name())) {
                throw new ConfigException.BadValue(
                        value.origin(), "workflow.roles", "Duplicate role: " + spec.name());
            }
            var directory = root.resolve("roles").resolve(spec.name());
            if (!Files.isDirectory(directory)) {
                throw new IllegalArgumentException("Role directory not found: " + directory);
            }
            var defaults = variablesFile(directory.resolve("defaults").resolve("main.yaml"));
            var roleVars = variablesFile(directory.resolve("vars").resolve("main.yaml"));
            var inherited = new LinkedHashMap<String, Object>(defaults);
            inherited.putAll(workflowVars);
            inherited.putAll(roleVars);
            inherited.putAll(spec.vars());
            var taskFile = directory.resolve("tasks").resolve("main.yaml");
            if (!Files.isRegularFile(taskFile)) {
                throw new IOException("Role tasks not found: " + taskFile);
            }
            var canonical = identity(taskFile);
            if (!stack.add(canonical)) {
                throw new IOException("Include cycle: " + taskFile);
            }
            try {
                var embedded =
                        YamlConfiguration.loadValue(taskFile, YamlConfiguration.read(taskFile));
                appendDocument(
                        root,
                        taskFile,
                        embedded,
                        inherited,
                        spec.tags(),
                        Map.of(),
                        tasks,
                        taskSources,
                        stack,
                        usedRoles,
                        false);
            } finally {
                stack.remove(canonical);
            }
        }
    }

    private static Map<String, Object> variablesFile(Path file) throws IOException {
        if (!Files.isRegularFile(file)) return Map.of();
        var config = YamlConfiguration.load(file, YamlConfiguration.read(file));
        var fields = new Fields(config.root(), file.toString());
        for (var key : fields.values().keySet()) fields.checkName(key, key);
        return fields.values().unwrapped();
    }

    private static RoleSpec roleSpec(ConfigValue value, String path) {
        if (value.unwrapped() instanceof String name) {
            return new RoleSpec(checkRole(name, value, path), Map.of(), List.of());
        }
        var fields = Fields.mapping(value, path);
        fields.only(Set.of("name", "vars", "tags"));
        var name = checkRole(fields.string("name"), value, path);
        return new RoleSpec(
                name,
                fields.variables(),
                fields.names("tags", Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]*")));
    }

    private static String checkRole(String name, ConfigValue value, String path) {
        if (!ROLE.matcher(name).matches()) {
            throw new ConfigException.BadValue(
                    value.origin(), path, "Role name must match " + ROLE);
        }
        return name;
    }

    private static void appendDocument(
            Path root,
            Path file,
            ConfigValue value,
            Map<String, Object> inherited,
            List<String> inheritedTags,
            Map<String, Object> directiveVars,
            List<TaskDefinition> tasks,
            List<ConfigValue> taskSources,
            Set<Path> stack,
            Set<String> usedRoles,
            boolean allowRoles)
            throws IOException {
        if (value instanceof ConfigList list) {
            appendTaskValues(
                    root,
                    file,
                    list,
                    inherited,
                    inheritedTags,
                    directiveVars,
                    tasks,
                    taskSources,
                    stack,
                    usedRoles);
            return;
        }
        if (!(value instanceof ConfigObject object)) {
            throw new IOException(file + ": The YAML document must be a mapping or task list.");
        }
        var fields = new Fields(object, "workflow");
        fields.only(allowRoles ? TOP_LEVEL : INCLUDED_TOP_LEVEL);
        var vars = new LinkedHashMap<String, Object>(inherited);
        vars.putAll(fields.variables());
        vars.putAll(directiveVars);
        if (allowRoles) appendRoles(root, fields, vars, tasks, taskSources, stack, usedRoles);
        appendTaskValues(
                root,
                file,
                fields.list("tasks"),
                vars,
                inheritedTags,
                Map.of(),
                tasks,
                taskSources,
                stack,
                usedRoles);
    }

    private static void appendTasks(
            Path root,
            Path file,
            Fields fields,
            Map<String, Object> inherited,
            List<String> inheritedTags,
            Map<String, Object> directiveVars,
            List<TaskDefinition> tasks,
            List<ConfigValue> taskSources,
            Set<Path> stack,
            Set<String> usedRoles)
            throws IOException {
        appendTaskValues(
                root,
                file,
                fields.list("tasks"),
                inherited,
                inheritedTags,
                directiveVars,
                tasks,
                taskSources,
                stack,
                usedRoles);
    }

    private static void appendTaskValues(
            Path root,
            Path file,
            ConfigList values,
            Map<String, Object> inherited,
            List<String> inheritedTags,
            Map<String, Object> directiveVars,
            List<TaskDefinition> tasks,
            List<ConfigValue> taskSources,
            Set<Path> stack,
            Set<String> usedRoles)
            throws IOException {
        for (var value : values) {
            var task = Fields.mapping(value, "tasks[" + tasks.size() + "]");
            if (!task.has("include_tasks")) {
                tasks.add(TaskParser.parse(task, inherited, inheritedTags));
                taskSources.add(value);
                continue;
            }
            task.only(Set.of("include_tasks", "vars", "tags"));
            var includeVars = new LinkedHashMap<String, Object>(inherited);
            includeVars.putAll(directiveVars);
            includeVars.putAll(task.variables());
            var includeTags = new ArrayList<String>(inheritedTags);
            includeTags.addAll(task.names("tags", Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]*")));
            var target = includeTarget(task, file);
            if (stack.size() > MAX_INCLUDE_DEPTH) {
                throw new IOException("Include depth exceeds " + MAX_INCLUDE_DEPTH + ": " + target);
            }
            var canonical = identity(target);
            if (!stack.add(canonical)) {
                throw new IOException("Include cycle: " + target);
            }
            try {
                var embedded = YamlConfiguration.loadValue(target, YamlConfiguration.read(target));
                appendDocument(
                        root,
                        target,
                        embedded,
                        includeVars,
                        List.copyOf(includeTags),
                        Map.of(),
                        tasks,
                        taskSources,
                        stack,
                        usedRoles,
                        false);
            } finally {
                stack.remove(canonical);
            }
        }
    }

    private static Path includeTarget(Fields include, Path file) throws IOException {
        var raw = include.required("include_tasks");
        String target;
        if (raw.unwrapped() instanceof String path) {
            target = path;
        } else {
            var mapping = Fields.mapping(raw, include.path() + ".include_tasks");
            mapping.only(Set.of("file"));
            target = mapping.string("file");
        }
        Path path;
        try {
            path = Path.of(target);
        } catch (RuntimeException exception) {
            throw include.invalid("include_tasks", "Invalid include path: " + target);
        }
        var resolved = path.isAbsolute() ? path : file.getParent().resolve(path);
        resolved = resolved.normalize();
        if (!Files.isRegularFile(resolved)) {
            throw new IOException("Included workflow file not found: " + resolved);
        }
        return resolved;
    }

    private static Path identity(Path path) {
        try {
            return path.toRealPath();
        } catch (IOException exception) {
            return path.toAbsolutePath().normalize();
        }
    }

    private record RoleSpec(String name, Map<String, Object> vars, List<String> tags) {}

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

        List<String> names(String key, Pattern pattern) {
            if (!has(key)) return List.of();
            var names = new LinkedHashSet<String>();
            for (var value : list(key)) {
                if (!(value.unwrapped() instanceof String name)
                        || !pattern.matcher(name).matches()
                        || !names.add(name)) {
                    throw new ConfigException.BadValue(
                            value.origin(),
                            path + "." + key,
                            "Expected unique names matching " + pattern);
                }
            }
            return List.copyOf(names);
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
