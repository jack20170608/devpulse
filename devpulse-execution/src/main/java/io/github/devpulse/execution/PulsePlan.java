package io.github.devpulse.execution;

import io.github.devpulse.core.dag.DaemonOptions;
import io.github.devpulse.core.dag.DagGraph;
import io.github.devpulse.core.dag.DagWorkflow;
import io.github.devpulse.core.dag.TaskKey;
import io.github.devpulse.execution.PlanningException.Scope;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public record PulsePlan(
        DagGraph graph,
        List<WorkflowTask> tasks,
        Map<String, DaemonOptions> daemonOptions,
        Map<String, Object> vars) {
    public PulsePlan {
        tasks = List.copyOf(tasks);
        daemonOptions = Map.copyOf(daemonOptions);
        vars = vars == null ? Map.of() : java.util.Collections.unmodifiableMap(new LinkedHashMap<>(vars));
    }

    static PulsePlan create(
            List<WorkflowTask> definitions,
            Map<String, DaemonOptions> daemonOptions,
            Map<String, Object> vars) {
        if (definitions.isEmpty()) {
            throw new PlanningException(
                    Scope.WORKFLOW, null, "tasks", "At least one task is required.");
        }
        var tasks = new LinkedHashMap<String, WorkflowTask>();
        var keys = new LinkedHashMap<String, TaskKey<?>>();
        var planning = DagGraph.builder();
        for (var task : definitions) {
            validateTask(task);
            if (tasks.put(task.id(), task) != null) {
                throw invalidTask(task, "id", "Duplicate task id: " + task.id());
            }
            keys.put(task.id(), key(task));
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
                planning.node(keys.get(task.id()), needs);
            }
            graph = planning.build();
        } catch (DagGraph.InvalidGraph exception) {
            throw invalidTask(tasks.get(exception.task().id()), "needs", exception.getMessage());
        }
        var ancestors = ancestors(tasks);
        var registers = new LinkedHashMap<String, WorkflowTask>();
        for (var task : definitions) {
            if (task.register() != null && registers.put(task.register(), task) != null) {
                throw invalidTask(task, "register", "Duplicate register name: " + task.register());
            }
        }
        for (var task : definitions) {
            var references = references(task);
            for (var entry : references.entrySet()) {
                if (!registers.containsKey(entry.getKey())) {
                    continue;
                }
                if (entry.getKey().equals(task.register())
                        || !ancestors.get(task.id()).contains(registers.get(entry.getKey()).id())) {
                    throw invalidTask(
                            task,
                            entry.getValue(),
                            "Register "
                                    + entry.getKey()
                                    + " can only be referenced by descendants.");
                }
            }
        }
        var ordered =
                graph.topologicalOrder().stream().map(key -> tasks.get(key.id())).toList();
        var options = new LinkedHashMap<String, DaemonOptions>();
        for (var task : definitions) {
            if (task.action() instanceof TaskAction.Daemon daemon) {
                options.put(
                        task.id(),
                        daemonOptions.getOrDefault(task.id(), daemon.options()));
            }
        }
        return new PulsePlan(graph, ordered, options, vars);
    }

    public DagWorkflow workflow(TaskRuntime runtime) {
        return workflow(runtime, Map.of());
    }

    DagWorkflow workflow(TaskRuntime runtime, Map<String, TaskResult> reused) {
        var workflow = DagWorkflow.builder(graph);
        for (var task : tasks) {
            if (task.isDaemon()) {
                workflow.daemon(
                        TaskKey.of(task.id(), ProcessHandle.class),
                        runtime.daemon(task),
                        daemonOptions.get(task.id()));
            } else {
                workflow.task(
                        TaskKey.of(task.id(), TaskResult.class),
                        runtime.task(task, reused.get(task.id())),
                        TaskAction.noRetry());
            }
        }
        return workflow.build();
    }

    private static TaskKey<?> key(WorkflowTask task) {
        try {
            return task.isDaemon()
                    ? TaskKey.of(task.id(), ProcessHandle.class)
                    : TaskKey.of(task.id(), TaskResult.class);
        } catch (IllegalArgumentException exception) {
            throw invalidTask(task, "id", exception.getMessage());
        }
    }

    private static void validateTask(WorkflowTask task) {
        if (task.id() == null || task.id().isBlank()) {
            throw invalidTask(task, "id", "Must not be blank.");
        }
        if (task.retries() < 1 || task.retries() > 10) {
            throw invalidTask(task, "retries", "Must be between 1 and 10.");
        }
        if (task.action() instanceof TaskAction.Daemon daemon) {
            if (daemon.run().isBlank() || daemon.spec().readyCommand().isBlank()) {
                throw invalidTask(task, "daemon", "Daemon commands must not be blank.");
            }
        }
        if (task.action() instanceof TaskAction.Shell shell && shell.command().isBlank()) {
            throw invalidTask(task, "shell", "Command must not be blank.");
        }
        if (task.action() instanceof TaskAction.Fail failure && failure.msg().isBlank()) {
            throw invalidTask(task, "fail", "Message must not be blank.");
        }
    }

    private static Map<String, Set<String>> ancestors(Map<String, WorkflowTask> tasks) {
        var result = new LinkedHashMap<String, Set<String>>();
        for (var task : tasks.values()) {
            var seen = new LinkedHashSet<String>();
            var queue = new ArrayDeque<String>(task.needs());
            while (!queue.isEmpty()) {
                var current = queue.removeFirst();
                if (seen.add(current)) {
                    var next = tasks.get(current);
                    if (next != null) {
                        queue.addAll(next.needs());
                    }
                }
            }
            result.put(task.id(), seen);
        }
        return result;
    }

    private static Map<String, String> references(WorkflowTask task) {
        var result = new LinkedHashMap<String, String>();
        addVariables(task.when(), null, "when", result);
        addVariables(task.until(), null, "until", result);
        addVariables(task.failedWhen(), null, "failed_when", result);
        addTemplateVariables(task.name(), "name", result);
        addTemplateVariables(task.chdir(), "args.chdir", result);
        for (var value : task.environment().values()) {
            addTemplateVariables(value, "environment", result);
        }
        addValueVariables(task.vars(), "vars", result);
        addValueVariables(task.loop(), "loop", result);
        switch (task.action()) {
            case TaskAction.Shell shell ->
                    addTemplateVariables(shell.command(), "shell", result);
            case TaskAction.Daemon daemon -> {
                addTemplateVariables(daemon.run(), "daemon.run", result);
                addTemplateVariables(daemon.spec().readyCommand(), "daemon.ready.cmd", result);
                addTemplateVariables(daemon.spec().stopCommand(), "daemon.stop", result);
            }
            case TaskAction.Debug debug -> addTemplateVariables(debug.msg(), "debug", result);
            case TaskAction.Assert assertion -> {
                addVariables(assertion.that(), null, "assert.that", result);
                addTemplateVariables(assertion.msg(), "assert.msg", result);
            }
            case TaskAction.Fail failure -> addTemplateVariables(failure.msg(), "fail", result);
        }
        return result;
    }

    private static void addVariables(
            String expression, Object unused, String field, Map<String, String> result) {
        if (expression == null) {
            return;
        }
        for (var variable : ExpressionEngine.variablesInExpression(expression)) {
            result.putIfAbsent(variable, field);
        }
    }

    private static void addTemplateVariables(
            String template, String field, Map<String, String> result) {
        if (template == null) {
            return;
        }
        for (var variable : ExpressionEngine.variablesInTemplate(template)) {
            result.putIfAbsent(variable, field);
        }
    }

    private static void addValueVariables(
            Object value, String field, Map<String, String> result) {
        if (value instanceof String text) {
            addTemplateVariables(text, field, result);
        } else if (value instanceof Map<?, ?> map) {
            for (var item : map.values()) {
                addValueVariables(item, field, result);
            }
        } else if (value instanceof List<?> list) {
            for (var item : list) {
                addValueVariables(item, field, result);
            }
        }
    }

    private static PlanningException invalidTask(WorkflowTask task, String field, String message) {
        return new PlanningException(Scope.TASK, task == null ? null : task.id(), field, message);
    }
}
