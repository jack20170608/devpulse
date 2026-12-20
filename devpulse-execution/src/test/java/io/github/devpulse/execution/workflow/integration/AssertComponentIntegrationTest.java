package io.github.devpulse.execution.workflow.integration;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.core.dag.DagRun;
import io.github.devpulse.execution.workflow.TaskOutcome;
import io.github.devpulse.execution.workflow.TaskResult;
import io.github.devpulse.execution.workflow.TaskRuntime;
import org.junit.jupiter.api.Test;

class AssertComponentIntegrationTest extends WorkflowComponentSupport {
    @Test
    void passesExpressionAssertionsAndSkipsOnlyTheFalseLoopItem() throws Exception {
        var run = run(yaml("assert/pass.yaml"));

        assertThat(run.result().state()).isEqualTo(DagRun.RunState.SUCCESS);
        var pass = run.task("pass");
        assertThat(pass.outcome()).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(pass.attempts()).isOne();
        assertThat(pass.rc()).isNull();
        var looped = run.task("looped");
        assertThat(looped.results()).extracting(TaskResult::skipped).containsExactly(false, true);
        assertThat(looped.results().get(1).skipReason())
                .isEqualTo(TaskResult.SkipReason.CONDITION_FALSE);
    }

    @Test
    void failsWithDefaultCustomTemplatedNoLogAndUndefinedMessages() throws Exception {
        var run = run(yaml("assert/failures.yaml"));

        assertThat(run.result().state()).isEqualTo(DagRun.RunState.FAILED);
        assertThat(run.node("no-message").error()).hasMessage("Assertion failed.");
        assertThat(run.node("custom").error())
                .isInstanceOf(TaskRuntime.Failure.class)
                .hasMessage("custom broken");
        assertThat(run.task("custom").attempts()).isOne();
        assertThat(run.node("child").state()).isEqualTo(DagRun.NodeState.SKIPPED);
        assertThat(run.task("retried").attempts()).isEqualTo(2);
        assertThat(run.node("retried").error()).hasMessage("broken");
        assertThat(run.node("hidden").error()).hasMessage("Assertion failed (no_log).");
        assertThat(run.console()).doesNotContain("secret assert message", "never");
        var skipped = run.task("skipped");
        assertThat(skipped.outcome()).isEqualTo(TaskOutcome.SKIPPED);
        assertThat(skipped.attempts()).isZero();
        assertThat(run.node("undefined").error())
                .hasMessageContaining("Undefined variable: missing_variable");
        assertThat(run.task("undefined").attempts()).isOne();
        assertThat(run.task("independent").outcome()).isEqualTo(TaskOutcome.SUCCESS);
    }
}
