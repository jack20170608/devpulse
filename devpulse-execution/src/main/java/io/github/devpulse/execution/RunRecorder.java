package io.github.devpulse.execution;

import io.github.devpulse.core.dag.DagDaemon;
import io.github.devpulse.core.dag.DagRun;
import io.github.devpulse.core.dag.DagWorkflow;
import io.github.devpulse.core.dag.TaskKey;
import io.github.devpulse.execution.workflow.TaskOutcome;
import io.github.devpulse.execution.workflow.TaskResult;
import io.github.devpulse.execution.workflow.TaskRuntime;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;

/** Records language outcomes even when the scheduler deliberately releases a skipped node. */
record RunRecorder(DagWorkflow workflow, RunHistory.Writer history, TaskRuntime runtime)
        implements DagRun.Listener {
    @Override
    public void onEvent(DagRun.Event event) {
        if (event.task() == null) return;
        try {
            if (event.daemon() != null) {
                health(event.task(), event.daemon());
            } else if (event.result().state() == DagRun.NodeState.RUNNING) {
                history.started(event.task().id());
            } else if (event.result().state().isTerminal()) {
                persist(event.task(), event.result());
            }
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    void health(TaskKey<?> key, DagRun.DaemonResult daemon) throws IOException {
        if (daemon.checkedAt() == null) return;
        var task =
                history.snapshot().tasks().stream()
                        .filter(t -> t.name().equals(key.id()))
                        .findFirst()
                        .orElseThrow();
        if (task.skipped()) return;
        var error = message(daemon.error());
        history.daemonChecked(key.id(), daemon.health(), error, daemon.checkedAt());
        if (task.state() == RunHistory.State.READY && daemon.health() != DagDaemon.Health.READY) {
            save(
                    key.id(),
                    RunHistory.State.FAILED,
                    TaskResult.attempt(TaskOutcome.FAILED, null, task.attempts(), null),
                    error == null ? "Daemon " + daemon.health() : error,
                    daemon.checkedAt());
        }
    }

    void persist(TaskKey<?> key, DagRun.NodeResult node) throws IOException {
        if (!node.state().isTerminal()) return;
        var result =
                switch (node.state()) {
                    case SUCCESS -> (TaskResult) node.value();
                    case FAILED, TIMED_OUT ->
                            node.error() instanceof TaskRuntime.Failure failure
                                    ? failure.result()
                                    : TaskResult.attempt(
                                            TaskOutcome.FAILED, null, node.attempts(), null);
                    case SKIPPED ->
                            TaskResult.skipped(
                                    null,
                                    node.error() != null
                                                    && "end_play".equals(node.error().getMessage())
                                            ? TaskResult.SkipReason.END_PLAY
                                            : TaskResult.SkipReason.DEPENDENCY_FAILED);
                    case CANCELLED -> {
                        var partial = runtime.interrupted(key.id());
                        yield partial != null
                                ? partial
                                : TaskResult.attempt(
                                        TaskOutcome.CANCELLED, null, node.attempts(), null);
                    }
                    default -> throw new IllegalStateException("Not terminal: " + node.state());
                };
        var state =
                result.outcome() == TaskOutcome.SUCCESS && workflow.isDaemon(key)
                        ? RunHistory.State.READY
                        : RunHistory.State.valueOf(result.outcome().name());
        save(
                key.id(),
                state,
                result,
                message(node.error()),
                state == RunHistory.State.READY ? null : node.finishedAt());
    }

    private void save(
            String id, RunHistory.State state, TaskResult result, String error, Instant time)
            throws IOException {
        history.completed(
                id, state, result.rc(), error, time, result.attempts(), result.outputs(), result);
    }

    private static String message(Throwable error) {
        return error == null ? null : error.toString();
    }
}
