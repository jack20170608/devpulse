package io.github.devpulse.execution.workflow;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Per-run, write-once results. A task sees only registers its plan authorized it to read. */
public final class RegisterStore {
    private final WorkflowPlan plan;
    private final VariableScope globals;
    private final Map<String, Set<String>> reads;
    private final Map<String, TaskResult> results = new ConcurrentHashMap<>();

    RegisterStore(WorkflowPlan plan, VariableScope globals, Map<String, Set<String>> reads) {
        this.plan = plan;
        this.globals = globals;
        this.reads = reads;
    }

    public void publish(String taskId, TaskResult result) {
        var name = plan.task(taskId).register();
        if (name != null && results.putIfAbsent(name, Objects.requireNonNull(result)) != null) {
            throw new IllegalStateException("Register already published: " + name);
        }
    }

    public VariableScope scope(String taskId) {
        var task = plan.task(taskId);
        var visible = new LinkedHashMap<String, Object>(task.vars());
        for (var name : reads.get(taskId)) {
            var result = results.get(name);
            if (result == null) {
                throw new IllegalStateException("Register not published: " + name);
            }
            visible.put(name, result);
        }
        return globals.overlay(visible);
    }
}
