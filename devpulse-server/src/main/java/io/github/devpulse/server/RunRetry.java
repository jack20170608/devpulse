package io.github.devpulse.server;

import io.github.devpulse.execution.PlanManifest;
import io.github.devpulse.execution.RetryPlan;
import io.github.devpulse.execution.RunHistory;
import io.github.devpulse.execution.RunService;
import io.github.devpulse.execution.workflow.TaskAction;
import io.github.devpulse.execution.workflow.TaskDefinition;
import io.github.devpulse.execution.workflow.TaskOutcome;
import io.github.devpulse.execution.workflow.TaskResult;
import io.github.devpulse.execution.workflow.WorkflowPlan;
import io.github.devpulse.server.http.ApiException;
import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;

final class RunRetry {
    private RunRetry() {}

    static PlanManifest manifest(RunHistory history, String id) throws IOException {
        var manifest = history.plan(id);
        if (manifest.workflow() == null || manifest.workflow().path() == null) {
            throw new ApiException(409, "RETRY_REFUSED", "The run has no recorded workflow path.");
        }
        return manifest;
    }

    static RetryPlan plan(
            RunHistory.Snapshot parent,
            PlanManifest manifest,
            WorkflowPlan current,
            Path bash,
            boolean fromScratch) {
        var tasks = new LinkedHashMap<String, RunHistory.TaskState>();
        parent.tasks().forEach(task -> tasks.put(task.name(), task));
        var states = new LinkedHashMap<String, RunHistory.State>();
        var needs = new LinkedHashMap<String, List<String>>();
        var daemons = new LinkedHashSet<String>();
        for (var task : current.tasks()) {
            needs.put(task.id(), task.needs());
            if (task.action() instanceof TaskAction.Daemon) {
                daemons.add(task.id());
            }
            var previous = tasks.get(task.id());
            if (previous != null) {
                states.put(
                        task.id(),
                        previous.state() == RunHistory.State.SUCCESS && !complete(task, previous)
                                ? RunHistory.State.INTERRUPTED
                                : previous.state());
            }
        }
        return RetryPlan.compute(
                manifest,
                states,
                current.fingerprints(),
                needs,
                daemons,
                fromScratch || !bash.toString().equals(manifest.bash()));
    }

    private static boolean complete(TaskDefinition task, RunHistory.TaskState previous) {
        var result = previous.result();
        if (result == null
                || result.outcome() != TaskOutcome.SUCCESS
                || !task.action().key().equals(previous.action())
                || !previous.outputs().equals(result.outputs())) return false;
        if (task.loop() == null) return completeItem(task, result);
        if (result.results().isEmpty()
                || result.attempts() == 0
                || result.results().stream()
                        .anyMatch(item -> !item.skipped() && !completeItem(task, item)))
            return false;
        if (task.loop() instanceof TaskDefinition.Loop.Literal loop
                && !loop.values().equals(result.results().stream().map(TaskResult::item).toList()))
            return false;
        return TaskResult.aggregate(result.results()).equals(result);
    }

    static boolean completeItem(TaskDefinition task, TaskResult result) {
        if (result.outcome() != TaskOutcome.SUCCESS
                || result.attempts() <= 0
                || result.stdout() == null
                || result.stderr() == null) return false;
        if (task.action() instanceof TaskAction.Shell
                || task.action() instanceof TaskAction.Command) {
            return result.rc() != null
                    && result.outputs().keySet().containsAll(task.action().outputs());
        }
        return true;
    }

    static RunService.Reuse results(RunHistory.Snapshot parent, RetryPlan decision) {
        var names = new LinkedHashSet<>(decision.reuse());
        var reused = new LinkedHashMap<String, TaskResult>();
        for (var task : parent.tasks()) {
            if (names.contains(task.name())) {
                reused.put(task.name(), task.result());
            }
        }
        return new RunService.Reuse(parent.id(), reused);
    }
}
