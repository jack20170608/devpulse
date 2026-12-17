package io.github.devpulse.execution;

import io.github.devpulse.core.dag.DagDaemon;
import io.github.devpulse.core.dag.DagRun;
import io.github.devpulse.core.dag.DagWorkflow;
import io.github.devpulse.core.dag.TaskKey;
import io.github.devpulse.execution.workflow.TaskOutcome;
import io.github.devpulse.execution.workflow.TaskRuntime;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Map;
import java.util.Objects;

public final class WorkflowRun {
    /** How the run's daemons behaved, so a caller can classify why the run failed. */
    public enum DaemonOutcome {
        /** No daemon failed, or the run had no daemons. */
        NONE,
        /** A daemon never reached readiness, which points at startup rather than at a task. */
        NEVER_READY,
        /** A daemon had started and later became unavailable or exited. */
        LOST
    }

    public record Result(
            RunHistory.State state,
            int succeeded,
            int failed,
            int skipped,
            DaemonOutcome daemons,
            int cancelled) {
        public Result(
                RunHistory.State state,
                int succeeded,
                int failed,
                int skipped,
                DaemonOutcome daemons) {
            this(state, succeeded, failed, skipped, daemons, 0);
        }
    }

    /**
     * Classify daemon health for exit-code purposes.
     *
     * <p>The health value alone is not enough: {@code UNKNOWN} is both the initial value and the
     * value of an inconclusive check, so the startup node's outcome decides which. A successful
     * startup node means readiness had been reached; a skipped or cancelled node means the daemon
     * was never attempted and cannot be blamed.
     */
    static DaemonOutcome outcome(
            Map<TaskKey<?>, DagRun.NodeResult> tasks,
            Map<TaskKey<?>, DagRun.DaemonResult> daemons) {
        var outcome = DaemonOutcome.NONE;
        for (var entry : daemons.entrySet()) {
            var node = tasks.get(entry.getKey());
            if (node == null) {
                continue;
            }
            var classified = classify(node.state(), entry.getValue().health());
            if (classified == DaemonOutcome.NEVER_READY) {
                return DaemonOutcome.NEVER_READY;
            }
            if (classified == DaemonOutcome.LOST) {
                outcome = DaemonOutcome.LOST;
            }
        }
        return outcome;
    }

    private static DaemonOutcome classify(DagRun.NodeState state, DagDaemon.Health health) {
        return switch (health) {
            case READY -> DaemonOutcome.NONE;
            case STARTING -> DaemonOutcome.NEVER_READY;
            case UNAVAILABLE, EXITED -> DaemonOutcome.LOST;
            case UNKNOWN ->
                    switch (state) {
                        case SUCCESS -> DaemonOutcome.LOST;
                        case FAILED, TIMED_OUT -> DaemonOutcome.NEVER_READY;
                        case PENDING, RUNNING, RETRYING, SKIPPED, CANCELLED -> DaemonOutcome.NONE;
                    };
        };
    }

    private final RunHistory.Writer history;
    private final RunRecorder recorder;
    private final DagRun run;

    WorkflowRun(DagWorkflow workflow, RunHistory.Writer history, int jobs, TaskRuntime runtime) {
        this.history = Objects.requireNonNull(history, "history");
        recorder = new RunRecorder(workflow, history, runtime);
        run = workflow.newRun(jobs, recorder);
    }

    public Result execute() throws IOException, InterruptedException {
        try {
            var result = run.execute();
            var state = RunHistory.State.valueOf(result.state().name());
            history.ended(state);
            var succeeded = 0;
            var failed = 0;
            var skipped = 0;
            var cancelled = 0;
            for (var task : history.snapshot().tasks()) {
                if (task.outcome() == TaskOutcome.SUCCESS) succeeded++;
                else if (task.failed()) failed++;
                else if (task.skipped()) skipped++;
                else if (task.outcome() == TaskOutcome.CANCELLED) cancelled++;
            }
            return new Result(
                    state,
                    succeeded,
                    failed,
                    skipped,
                    outcome(result.tasks(), result.daemons()),
                    cancelled);
        } catch (InterruptedException exception) {
            finishFailure(RunHistory.State.CANCELLED, exception);
            throw exception;
        } catch (RuntimeException | Error exception) {
            finishFailure(RunHistory.State.FAILED, exception);
            var error = run.snapshot().error();
            if (error instanceof IOException io) {
                for (var suppressed : exception.getSuppressed()) {
                    if (suppressed != io) {
                        io.addSuppressed(suppressed);
                    }
                }
                throw io;
            }
            if (exception instanceof UncheckedIOException io) {
                throw io.getCause();
            }
            throw exception;
        }
    }

    public void cancel() {
        run.cancel();
    }

    private void finishFailure(RunHistory.State state, Throwable failure) {
        var snapshot = run.snapshot();
        try {
            for (var entry : snapshot.tasks().entrySet()) {
                recorder.persist(entry.getKey(), entry.getValue());
            }
            for (var entry : snapshot.daemons().entrySet()) {
                recorder.health(entry.getKey(), entry.getValue());
            }
            history.ended(state);
        } catch (IOException exception) {
            failure.addSuppressed(exception);
        }
    }
}
