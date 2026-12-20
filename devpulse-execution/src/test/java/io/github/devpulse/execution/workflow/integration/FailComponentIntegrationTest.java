package io.github.devpulse.execution.workflow.integration;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.core.dag.DagRun;
import io.github.devpulse.execution.workflow.TaskOutcome;
import org.junit.jupiter.api.Test;

class FailComponentIntegrationTest extends WorkflowComponentSupport {
    @Test
    void failsWithTemplatedMessageBlocksDependentsAndRunsIndependentBranch() throws Exception {
        var run = run(yaml("fail/basic.yaml"));

        assertThat(run.result().state()).isEqualTo(DagRun.RunState.FAILED);
        assertThat(run.task("plain").outcome()).isEqualTo(TaskOutcome.FAILED);
        assertThat(run.node("plain").error()).hasMessage("failed because broken");
        assertThat(run.node("mapping").error()).hasMessage("mapping broken");
        assertThat(run.task("plain").attempts()).isOne();
        assertThat(run.node("child").state()).isEqualTo(DagRun.NodeState.SKIPPED);
        assertThat(run.task("independent").outcome()).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(run.console()).contains("[independent] still-here").doesNotContain("blocked");
    }

    @Test
    void hidesNoLogMessageHonorsWhenAndRetriesUntilExhaustion() throws Exception {
        var run = run(yaml("fail/controls.yaml"));

        assertThat(run.result().state()).isEqualTo(DagRun.RunState.FAILED);
        assertThat(run.node("hidden").error()).hasMessage("Task failed (no_log).");
        assertThat(run.console()).doesNotContain("secret failure", "never");
        var skipped = run.task("skipped");
        assertThat(skipped.outcome()).isEqualTo(TaskOutcome.SKIPPED);
        assertThat(skipped.attempts()).isZero();
        var retried = run.task("retried");
        assertThat(retried.attempts()).isEqualTo(3);
        assertThat(run.node("retried").error()).hasMessage("retry me");
        var stopped = run.task("stopped");
        assertThat(stopped.attempts()).isOne();
        assertThat(run.node("stopped").error()).hasMessage("stop now");
        assertThat(run.node("after-stopped").state()).isEqualTo(DagRun.NodeState.SKIPPED);
    }
}
