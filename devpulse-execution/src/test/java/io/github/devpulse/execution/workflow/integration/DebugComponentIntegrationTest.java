package io.github.devpulse.execution.workflow.integration;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.core.dag.DagRun;
import io.github.devpulse.execution.workflow.TaskOutcome;
import io.github.devpulse.execution.workflow.TaskResult;
import io.github.devpulse.execution.workflow.TaskRuntime;
import org.junit.jupiter.api.Test;

class DebugComponentIntegrationTest extends WorkflowComponentSupport {
    @Test
    void printsTemplatedMessagesAndSupportsLoopsRetriesAndUntil() throws Exception {
        var run = run(yaml("debug/basic.yaml"));

        assertThat(run.result().state()).isEqualTo(DagRun.RunState.SUCCESS);
        assertThat(run.console())
                .contains(
                        "[plain] hello world",
                        "[mapping] mapping world",
                        "[looped] debug 0",
                        "[looped] item=a index=0")
                .doesNotContain("debug 1", "item=b");
        var plain = run.task("plain");
        assertThat(plain.outcome()).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(plain.rc()).isNull();
        assertThat(plain.stdout()).isEmpty();
        var looped = run.task("looped");
        assertThat(looped.results()).extracting(TaskResult::attempts).containsExactly(2, 0);
        assertThat(looped.results().get(1).skipReason())
                .isEqualTo(TaskResult.SkipReason.CONDITION_FALSE);
        assertThat(run.node("after").state()).isEqualTo(DagRun.NodeState.SUCCESS);
    }

    @Test
    void failsWhenUntilIsNeverSatisfiedAndHonorsNoLogAndWhen() throws Exception {
        var run = run(yaml("debug/failure.yaml"));

        assertThat(run.result().state()).isEqualTo(DagRun.RunState.FAILED);
        var unsatisfied = run.node("unsatisfied");
        assertThat(unsatisfied.state()).isEqualTo(DagRun.NodeState.FAILED);
        assertThat(unsatisfied.error()).hasMessage("until was not satisfied.");
        var failure = (TaskRuntime.Failure) unsatisfied.error();
        assertThat(failure.result().results()).hasSize(1);
        assertThat(failure.result().results().getFirst().attempts()).isEqualTo(2);
        assertThat(failure.result().results().getFirst().item()).isEqualTo("x");
        assertThat(run.console())
                .contains("[unsatisfied] try x")
                .doesNotContain("try y", "hidden-message", "secret message");
        var skipped = run.task("skipped");
        assertThat(skipped.outcome()).isEqualTo(TaskOutcome.SKIPPED);
        assertThat(skipped.attempts()).isZero();
        var hidden = run.task("hidden");
        assertThat(hidden.outcome()).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(hidden.stdout()).isEmpty();
        assertThat(run.task("check").outcome()).isEqualTo(TaskOutcome.SUCCESS);
    }
}
