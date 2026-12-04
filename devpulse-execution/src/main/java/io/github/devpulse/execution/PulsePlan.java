package io.github.devpulse.execution;

import io.github.devpulse.bash.BashResult;
import io.github.devpulse.bash.BashTaskAdapter;
import io.github.devpulse.bash.BashTaskDefinition;
import io.github.devpulse.bash.TaskInput;
import io.github.devpulse.core.dag.DaemonOptions;
import io.github.devpulse.core.dag.DagGraph;
import io.github.devpulse.core.dag.DagWorkflow;
import io.github.devpulse.core.dag.TaskKey;
import io.github.devpulse.execution.PlanningException.Scope;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public record PulsePlan(
        DagGraph graph, List<BashTaskDefinition> tasks, Map<String, DaemonOptions> daemonOptions) {
    public PulsePlan {
        tasks = List.copyOf(tasks);
        daemonOptions = Map.copyOf(daemonOptions);
    }

    static PulsePlan create(
            List<BashTaskDefinition> definitions, Map<String, DaemonOptions> daemonOptions) {
        if (definitions.isEmpty()) {
            throw new PlanningException(
                    Scope.WORKFLOW, null, "tasks", "At least one task is required.");
        }
        var tasks = new LinkedHashMap<String, BashTaskDefinition>();
        var keys = new LinkedHashMap<String, TaskKey<?>>();
        var planning = DagGraph.builder();
        for (var task : definitions) {
            validateTask(task);
            tasks.put(task.name(), task);
            keys.put(task.name(), key(task));
        }
        DagGraph graph;
        try {
            for (var task : definitions) {
                var needs =
                        task.needs().stream()
                                .map(name -> {
                                    var known = keys.get(name);
                                    if (known != null) {
                                        return known;
                                    }
                                    try {
                                        return TaskKey.of(name, Void.class);
                                    } catch (IllegalArgumentException exception) {
                                        throw invalidTask(
                                                task, "needs", "Unknown dependency: " + name);
                                    }
                                })
                                .toList();
                planning.node(keys.get(task.name()), needs);
            }
            graph = planning.build();
        } catch (DagGraph.InvalidGraph exception) {
            throw invalidTask(tasks.get(exception.task().id()), "needs", exception.getMessage());
        }
        for (var task : definitions) {
            validateInputs(task, tasks);
        }
        return new PulsePlan(
                graph,
                graph.topologicalOrder().stream().map(key -> tasks.get(key.id())).toList(),
                daemonOptions);
    }

    public DagWorkflow workflow(BashTaskAdapter adapter) {
        return workflow(adapter, Map.of());
    }

    DagWorkflow workflow(BashTaskAdapter adapter, Map<String, BashResult> reused) {
        var workflow = DagWorkflow.builder(graph);
        for (var task : tasks) {
            if (task.daemon() == null) {
                var previous = reused.get(task.name());
                workflow.task(
                        TaskKey.of(task.name(), BashResult.class),
                        previous == null ? adapter.task(task) : context -> previous,
                        task.options());
            } else {
                workflow.daemon(
                        TaskKey.of(task.name(), ProcessHandle.class),
                        adapter.daemon(task.command(), task.daemon()),
                        daemonOptions.get(task.name()));
            }
        }
        return workflow.build();
    }

    private static TaskKey<?> key(BashTaskDefinition task) {
        try {
            return task.daemon() == null
                    ? TaskKey.of(task.name(), BashResult.class)
                    : TaskKey.of(task.name(), ProcessHandle.class);
        } catch (IllegalArgumentException exception) {
            throw invalidTask(task, "name", exception.getMessage());
        }
    }

    private static void validateTask(BashTaskDefinition task) {
        if (task.command().isBlank()) {
            throw invalidTask(task, "cmd", "Must not be blank.");
        }
        var daemon = task.daemon();
        if (daemon != null) {
            if (daemon.readyCommand().isBlank()) {
                throw invalidTask(task, "ready.cmd", "Must not be blank.");
            }
            validateDuration(task, "stopTimeout", daemon.stopTimeout());
            if (daemon.stopCommand() != null && daemon.stopCommand().isBlank()) {
                throw invalidTask(task, "stop", "Must not be blank.");
            }
        }
    }

    /** A reference must name a declared output of a direct, non-daemon dependency. */
    private static void validateInputs(
            BashTaskDefinition task, Map<String, BashTaskDefinition> tasks) {
        for (var entry : task.inputs().entrySet()) {
            if (!(entry.getValue() instanceof TaskInput.OutputRef reference)) {
                continue;
            }
            var where = entry.getKey() + ": ";
            if (!task.needs().contains(reference.task())) {
                throw invalidTask(
                        task, "env", where + reference.task() + " is not listed in needs.");
            }
            var source = tasks.get(reference.task());
            if (source.daemon() != null) {
                throw invalidTask(
                        task, "env", where + "daemon " + reference.task() + " has no outputs.");
            }
            if (!source.outputs().contains(reference.key())) {
                throw invalidTask(
                        task,
                        "env",
                        where + reference.task() + " does not declare output " + reference.key());
            }
        }
    }

    private static void validateDuration(BashTaskDefinition task, String field, Duration value) {
        try {
            if (value.toNanos() <= 0) {
                throw invalidTask(task, field, "Must be a positive duration.");
            }
        } catch (ArithmeticException exception) {
            throw invalidTask(task, field, "Duration is too large.");
        }
    }

    private static PlanningException invalidTask(
            BashTaskDefinition task, String field, String message) {
        return new PlanningException(Scope.TASK, task.name(), field, message);
    }
}
