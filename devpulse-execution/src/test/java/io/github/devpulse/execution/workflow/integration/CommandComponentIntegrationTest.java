package io.github.devpulse.execution.workflow.integration;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.core.dag.DagRun;
import io.github.devpulse.execution.workflow.TaskOutcome;
import io.github.devpulse.execution.workflow.TaskResult;
import java.nio.file.Files;
import org.junit.jupiter.api.Test;

class CommandComponentIntegrationTest extends WorkflowComponentSupport {
    @Test
    void runsArgvAndStringFormsWithoutShellExpansion() throws Exception {
        var run = run(yaml("command/forms.yaml"));

        assertThat(run.result().state()).isEqualTo(DagRun.RunState.SUCCESS);
        assertThat(run.task("argv").stdout()).isEqualTo("hello world|$HOME|*");
        assertThat(run.task("string-form").stdout()).isEqualTo("a b|c d");
        assertThat(run.task("metachar").stdout()).isEqualTo("literal;$(touch shell-ran)");
        assertThat(run.task("escaped").stdout()).isEqualTo("a b");
        assertThat(workspace.resolve("shell-ran")).doesNotExist();
    }

    @Test
    void passesEnvironmentChdirAndOutputsToDownstreamRegisters() throws Exception {
        Files.createDirectories(workspace.resolve("sub"));
        var run = run(yaml("command/outputs.yaml"));

        assertThat(run.result().state()).isEqualTo(DagRun.RunState.SUCCESS);
        var produced = run.task("produce");
        assertThat(produced.rc()).isZero();
        assertThat(produced.stdout()).isEqualTo("visible");
        assertThat(produced.stderr()).isEqualTo("err");
        assertThat(produced.outputs()).containsEntry("greeting", "hello-world");
        assertThat(run.node("verify").state()).isEqualTo(DagRun.NodeState.SUCCESS);
        assertThat(Files.readString(workspace.resolve("greeting.txt"))).isEqualTo("hello-world");
        assertThat(run.task("hidden").stdout()).isEmpty();
        assertThat(run.console()).doesNotContain("[hidden] secret");
    }

    @Test
    void classifiesExitTimeoutFailedWhenMissingBinaryAndBadQuotes() throws Exception {
        var run = run(yaml("command/failures.yaml"));

        assertThat(run.result().state()).isEqualTo(DagRun.RunState.FAILED);
        var rescued = run.task("rescued");
        assertThat(rescued.outcome()).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(rescued.rc()).isEqualTo(4);
        assertThat(rescued.outputs()).containsEntry("v", "ok");
        var bad = run.task("bad");
        assertThat(bad.outcome()).isEqualTo(TaskOutcome.FAILED);
        assertThat(bad.rc()).isEqualTo(5);
        assertThat(run.node("child").state()).isEqualTo(DagRun.NodeState.SKIPPED);
        var slow = run.task("slow");
        assertThat(slow.outcome()).isEqualTo(TaskOutcome.FAILED);
        assertThat(slow.rc()).isNull();
        assertThat(run.node("slow").error()).hasMessageContaining("exceeded");
        var missing = run.task("missing");
        assertThat(missing.outcome()).isEqualTo(TaskOutcome.FAILED);
        assertThat(missing.rc()).isNull();
        assertThat(missing.attempts()).isOne();
        assertThat(run.node("missing").error()).hasMessageContaining("could not be started");
        assertThat(run.node("after-missing").state()).isEqualTo(DagRun.NodeState.SKIPPED);
        var unclosed = run.task("unclosed");
        assertThat(unclosed.outcome()).isEqualTo(TaskOutcome.FAILED);
        assertThat(run.node("unclosed").error()).hasMessageContaining("Unclosed quote");
        assertThat(run.task("independent").outcome()).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(run.console()).contains("[independent] ok");
    }

    @Test
    void loopsRetriesAndSkipsOnCreatesAndRemoves() throws Exception {
        Files.writeString(workspace.resolve("marker"), "x");
        var run = run(yaml("command/loop-skips.yaml"));

        assertThat(run.result().state()).isEqualTo(DagRun.RunState.SUCCESS);
        var looped = run.task("looped");
        assertThat(looped.attempts()).isEqualTo(4);
        assertThat(looped.results()).extracting(TaskResult::stdout).containsExactly("0a", "1b");
        assertThat(looped.results()).extracting(TaskResult::attempts).containsExactly(2, 2);
        assertThat(run.task("skip-creates").skipReason())
                .isEqualTo(TaskResult.SkipReason.ARGUMENT_SKIP);
        assertThat(workspace.resolve("ran-creates")).doesNotExist();
        assertThat(workspace.resolve("ran-removes")).doesNotExist();
    }
}
