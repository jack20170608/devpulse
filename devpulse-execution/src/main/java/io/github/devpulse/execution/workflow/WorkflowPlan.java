package io.github.devpulse.execution.workflow;

import com.typesafe.config.ConfigException;
import com.typesafe.config.ConfigObject;
import io.github.devpulse.core.dag.DagGraph;
import io.github.devpulse.core.dag.TaskKey;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.LinkedHashMap;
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
