package io.github.devpulse.execution.workflow;

import com.typesafe.config.ConfigException;
import com.typesafe.config.ConfigObject;
import io.github.devpulse.core.dag.DagGraph;
import io.github.devpulse.core.dag.TaskKey;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Only needs determines scheduling. Register reads are checked against those edges, never added.
 */
public final class WorkflowPlan {
    private final DagGraph graph;
    private final Map<String, TaskDefinition> definitions;
    private final List<TaskDefinition> tasks;
    private final VariableScope globals;
    private final Map<String, Set<String>> reads;
    private final Map<String, String> fingerprints;
    private final List<String> tags;
    private final List<String> skipTags;

    private WorkflowPlan(
            DagGraph graph,
            Map<String, TaskDefinition> definitions,
            List<TaskDefinition> tasks,
            VariableScope globals,
            Map<String, Set<String>> reads,
            Map<String, String> fingerprints,
            List<String> tags,
            List<String> skipTags) {
        this.graph = graph;
        this.definitions = Map.copyOf(definitions);
        this.tasks = List.copyOf(tasks);
        this.globals = globals;
        this.reads = Map.copyOf(reads);
        this.fingerprints = fingerprints;
        this.tags = List.copyOf(tags);
        this.skipTags = List.copyOf(skipTags);
    }

    private WorkflowPlan(
            WorkflowConfiguration config,
            DagGraph graph,
            Map<String, TaskDefinition> definitions,
            Map<String, ConfigObject> sources) {
        this.graph = graph;
        this.definitions = Map.copyOf(definitions);
        tasks = graph.topologicalOrder().stream().map(key -> definitions.get(key.id())).toList();
        globals = VariableScope.of(config.vars());
        var registers = new LinkedHashMap<String, TaskDefinition>();
        for (var task : tasks) {
            if (task.register() != null && registers.putIfAbsent(task.register(), task) != null) {
                throw new ConfigException.BadValue(
                        sources.get(task.id()).get("register").origin(),
                        "register",
                        "Duplicate register: " + task.register());
            }
        }
        var inputs = new LinkedHashMap<String, Set<String>>();
        var hashes = new LinkedHashMap<String, String>();
        for (var task : tasks) {
            var source = sources.get(task.id());
            var references = new TaskReferences(task, source.toConfig(), registers);
            inputs.put(task.id(), references.validate(this));
            hashes.put(
                    task.id(),
                    TaskFingerprints.of(
                            source, config.vars(), task.vars(), references.variables()));
        }
        reads = Map.copyOf(inputs);
        fingerprints = java.util.Collections.unmodifiableMap(hashes);
        tags = List.of();
        skipTags = List.of();
    }

    static WorkflowPlan create(WorkflowConfiguration config) {
        var definitions = new LinkedHashMap<String, TaskDefinition>();
        var sources = new LinkedHashMap<String, ConfigObject>();
        var values = config.source().getList("tasks");
        var builder = DagGraph.builder();
        try {
            for (var task : config.tasks()) {
                sources.put(task.id(), (ConfigObject) values.get(definitions.size()));
                definitions.put(task.id(), task);
                var needs = task.needs().stream().<TaskKey<?>>map(WorkflowPlan::key).toList();
                builder.node(key(task.id()), needs);
            }
            return new WorkflowPlan(config, builder.build(), definitions, sources);
        } catch (DagGraph.InvalidGraph error) {
            var task = sources.get(error.task().id());
            var origin = task.containsKey("needs") ? task.get("needs").origin() : task.origin();
            throw new ConfigException.BadValue(
                    origin, error.task().id() + ".needs", error.getMessage());
        }
    }

    public static TaskKey<TaskResult> key(String id) {
        return TaskKey.of(id, TaskResult.class);
    }

    /** Select tasks by tags; dependencies are included and skipped tags remove descendants. */
    public WorkflowPlan select(List<String> tags, List<String> skipTags) {
        var selected = new LinkedHashSet<String>();
        var include = tags == null ? List.<String>of() : tags;
        var skip = skipTags == null ? List.<String>of() : skipTags;
        if (include.isEmpty()) {
            selected.addAll(definitions.keySet());
        } else {
            for (var task : definitions.values()) {
                if (task.tags().stream().anyMatch(include::contains)) selected.add(task.id());
            }
            if (selected.isEmpty()) {
                throw new IllegalArgumentException("No tasks matched tags: " + include);
            }
            var queue = new ArrayDeque<>(selected);
            while (!queue.isEmpty()) {
                var current = queue.removeFirst();
                for (var need : definitions.get(current).needs()) {
                    if (selected.add(need)) queue.addLast(need);
                }
            }
        }
        if (!skip.isEmpty()) {
            var excluded = new LinkedHashSet<String>();
            for (var task : definitions.values()) {
                if (task.tags().stream().anyMatch(skip::contains)) excluded.add(task.id());
            }
            var queue = new ArrayDeque<>(excluded);
            while (!queue.isEmpty()) {
                var current = queue.removeFirst();
                for (var task : definitions.values()) {
                    if (task.needs().contains(current) && excluded.add(task.id())) {
                        queue.addLast(task.id());
                    }
                }
            }
            selected.removeAll(excluded);
        }
        if (selected.isEmpty()) {
            throw new IllegalArgumentException("No tasks remain after tag selection.");
        }
        if (selected.size() == definitions.size()) return this;
        var builder = DagGraph.builder();
        for (var task : definitions.values()) {
            if (selected.contains(task.id())) {
                var needs =
                        task.needs().stream()
                                .filter(selected::contains)
                                .<TaskKey<?>>map(WorkflowPlan::key)
                                .toList();
                builder.node(key(task.id()), needs);
            }
        }
        var graph = builder.build();
        var tasks =
                graph.topologicalOrder().stream().map(key -> definitions.get(key.id())).toList();
        var selectedReads = new LinkedHashMap<String, Set<String>>();
        var selectedFingerprints = new LinkedHashMap<String, String>();
        for (var task : tasks) {
            selectedReads.put(task.id(), reads.get(task.id()));
            selectedFingerprints.put(task.id(), fingerprints.get(task.id()));
        }
        return new WorkflowPlan(
                graph,
                definitions,
                tasks,
                globals,
                selectedReads,
                selectedFingerprints,
                include,
                skip);
    }

    public List<String> tags() {
        return tags;
    }

    public List<String> skipTags() {
        return skipTags;
    }

    public DagGraph graph() {
        return graph;
    }

    public Map<String, String> fingerprints() {
        return fingerprints;
    }

    public List<TaskDefinition> tasks() {
        return tasks;
    }

    public TaskDefinition task(String id) {
        var task = definitions.get(id);
        if (task == null) throw new IllegalArgumentException("Unknown task: " + id);
        return task;
    }

    public Set<String> ancestors(String id) {
        var pending = new ArrayDeque<>(task(id).needs());
        var seen = new HashSet<String>();
        while (!pending.isEmpty()) {
            var next = pending.removeFirst();
            if (seen.add(next)) pending.addAll(task(next).needs());
        }
        return Set.copyOf(seen);
    }

    public RegisterStore newRegisters() {
        return new RegisterStore(this, globals, reads);
    }
}
