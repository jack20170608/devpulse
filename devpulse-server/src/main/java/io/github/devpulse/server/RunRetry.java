package io.github.devpulse.server;

import io.github.devpulse.execution.PlanManifest;
import io.github.devpulse.execution.PulsePlan;
import io.github.devpulse.execution.RetryPlan;
import io.github.devpulse.execution.RunHistory;
import io.github.devpulse.execution.RunService;
import io.github.devpulse.execution.TaskFingerprints;
import io.github.devpulse.execution.TaskResult;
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
            PulsePlan current,
            Path bash,
            boolean fromScratch) {
        var tasks = new LinkedHashMap<String, RunHistory.TaskState>();
        parent.tasks().forEach(task -> tasks.put(task.name(), task));
        var states = new LinkedHashMap<String, RunHistory.State>();
        var needs = new LinkedHashMap<String, List<String>>();
        var daemons = new LinkedHashSet<String>();
        for (var task : current.tasks()) {
            needs.put(task.id(), task.needs());
            if (task.isDaemon()) {
                daemons.add(task.id());
            }
            var previous = tasks.get(task.id());
            if (previous != null) {
                states.put(
                        task.id(),
                        previous.outputs().keySet().containsAll(task.outputs())
                                ? previous.state()
                                : RunHistory.State.INTERRUPTED);
            }
        }
        return RetryPlan.compute(
                manifest,
                states,
                TaskFingerprints.of(current.tasks(), current.daemonOptions(), current.vars()),
                needs,
                daemons,
                fromScratch || !bash.toString().equals(manifest.bash()));
    }

    static RunService.Reuse results(RunHistory.Snapshot parent, RetryPlan decision) {
        var names = new LinkedHashSet<>(decision.reuse());
        var reused = new LinkedHashMap<String, TaskResult>();
        for (var task : parent.tasks()) {
            if (names.contains(task.name())) {
                reused.put(
                        task.name(),
                        TaskResult.success(0, "", "", 0, task.outputs(), null));
            }
        }
        return new RunService.Reuse(parent.id(), reused);
    }
}
