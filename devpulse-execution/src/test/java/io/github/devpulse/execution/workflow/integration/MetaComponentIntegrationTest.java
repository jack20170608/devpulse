package io.github.devpulse.execution.workflow.integration;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.core.dag.DagRun;
import io.github.devpulse.execution.RunHistory;
import io.github.devpulse.execution.workflow.TaskOutcome;
import io.github.devpulse.execution.workflow.TaskResult;
import org.junit.jupiter.api.Test;

class MetaComponentIntegrationTest extends WorkflowComponentSupport {
    @Test
    void noopAndFlushHandlersSucceedWithoutProcessAndPublishRegister() throws Exception {
        var run = run(yaml("meta/ok.yaml"));

        assertThat(run.result().state()).isEqualTo(DagRun.RunState.SUCCESS);
        var noop = run.task("noop");
        assertThat(noop.outcome()).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(noop.attempts()).isOne();
        assertThat(noop.rc()).isNull();
        assertThat(run.task("flush").outcome()).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(run.task("check").outcome()).isEqualTo(TaskOutcome.SUCCESS);
    }

    @Test
    void endPlaySkipsRemainingTasksAndRecordsEndPlayReason() throws Exception {
        var recorded = runRecorded(yaml("meta/end-play.yaml"));

        assertThat(recorded.outcome().state()).isEqualTo(RunHistory.State.SUCCESS);
        assertThat(recorded.task("stop").outcome()).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(recorded.task("after").state()).isEqualTo(RunHistory.State.SKIPPED);
        assertThat(recorded.task("after").skipReason()).isEqualTo(TaskResult.SkipReason.END_PLAY);
        assertThat(recorded.task("after-noop").state()).isEqualTo(RunHistory.State.SKIPPED);
        assertThat(recorded.task("after-noop").skipReason())
                .isEqualTo(TaskResult.SkipReason.END_PLAY);
    }

    @Test
    void disabledEndPlayDoesNotStopAndEndPlayDoesNotHideFailures() throws Exception {
        var run = run(yaml("meta/guards.yaml"));

        assertThat(run.result().state()).isEqualTo(DagRun.RunState.FAILED);
        assertThat(run.task("disabled").outcome()).isEqualTo(TaskOutcome.SKIPPED);
        assertThat(run.task("still-runs").outcome()).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(run.console())
                .contains("[still-runs] still-runs")
                .doesNotContain("[after-stop] skipped");
        assertThat(run.node("after-stop").state()).isEqualTo(DagRun.NodeState.SKIPPED);
        assertThat(run.task("fail-task").outcome()).isEqualTo(TaskOutcome.FAILED);
    }
}
