package io.github.devpulse.execution.workflow.integration;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.core.dag.DagRun;
import io.github.devpulse.execution.workflow.TaskOutcome;
import io.github.devpulse.execution.workflow.TaskResult;
import io.github.devpulse.execution.workflow.TaskRuntime;
import java.nio.file.Files;
import org.junit.jupiter.api.Test;

class ShellComponentIntegrationTest extends WorkflowComponentSupport {
    @Test
    void runsScriptWithVarsEnvironmentChdirOutputsAndRegister() throws Exception {
        Files.createDirectories(workspace.resolve("sub"));
        var run = run(yaml("shell/execution.yaml"));

        assertThat(run.result().state()).isEqualTo(DagRun.RunState.SUCCESS);
        var produce = run.task("produce");
        assertThat(produce.rc()).isZero();
        assertThat(produce.outputs()).containsEntry("summary", "ready-task");
        assertThat(produce.stderr()).isEqualTo("warn\n");
        assertThat(Files.readString(workspace.resolve("sub/seen.txt")))
                .startsWith("task/3/true/")
                .endsWith("/sub\n");
        assertThat(Files.readString(workspace.resolve("summary.txt"))).isEqualTo("ready-task");
    }

    @Test
    void runsLoopsWithWhenRetriesUntilDelayAndLoopControl() throws Exception {
        var run = run(yaml("shell/loop.yaml"));

        assertThat(run.result().state()).isEqualTo(DagRun.RunState.SUCCESS);
        var items = run.task("items");
        assertThat(items.attempts()).isEqualTo(4);
        assertThat(items.results()).extracting(TaskResult::attempts).containsExactly(2, 0, 2);
        assertThat(items.results().get(0).stdout()).contains("one|0|1|0|true|false");
        assertThat(items.results().get(2).stdout()).contains("three|2|3|2|false|true");
        assertThat(items.results().get(1).skipReason())
                .isEqualTo(TaskResult.SkipReason.CONDITION_FALSE);
        assertThat(run.console())
                .contains("item 0: one", "item 2: three")
                .doesNotContain("item 1: skip");
    }

    @Test
    void classifiesNonzeroExitTimeoutAndFailedWhen() throws Exception {
        var run = run(yaml("shell/failures.yaml"));

        assertThat(run.result().state()).isEqualTo(DagRun.RunState.FAILED);
        var rescued = run.task("rescued");
        assertThat(rescued.outcome()).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(rescued.rc()).isEqualTo(3);
        assertThat(rescued.stdout()).isEqualTo("out");
        assertThat(rescued.outputs()).containsEntry("value", "ok");
        var bad = run.task("bad");
        assertThat(bad.outcome()).isEqualTo(TaskOutcome.FAILED);
        assertThat(bad.rc()).isEqualTo(4);
        assertThat(bad.attempts()).isOne();
        assertThat(run.node("child").state()).isEqualTo(DagRun.NodeState.SKIPPED);
        assertThat(workspace.resolve("child-ran")).doesNotExist();
        var slow = run.task("slow");
        assertThat(slow.outcome()).isEqualTo(TaskOutcome.FAILED);
        assertThat(slow.attempts()).isEqualTo(2);
        assertThat(slow.rc()).isNull();
        assertThat(run.node("slow").error())
                .isInstanceOf(TaskRuntime.Failure.class)
                .hasMessageContaining("exceeded");
        assertThat(run.task("independent").outcome()).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(run.console()).contains("[independent] still-ran");
    }

    @Test
    void skipsOnCreatesAndRemovesAndHidesNoLogOutputButKeepsOutputs() throws Exception {
        Files.createDirectories(workspace.resolve("sub"));
        Files.writeString(workspace.resolve("sub/marker"), "x");
        Files.writeString(workspace.resolve("present"), "x");
        var run = run(yaml("shell/skips-no-log.yaml"));

        assertThat(run.result().state()).isEqualTo(DagRun.RunState.SUCCESS);
        for (var id : new String[] {"skip-creates", "skip-removes"}) {
            var skipped = run.task(id);
            assertThat(skipped.outcome()).isEqualTo(TaskOutcome.SKIPPED);
            assertThat(skipped.skipReason()).isEqualTo(TaskResult.SkipReason.ARGUMENT_SKIP);
            assertThat(skipped.attempts()).isZero();
        }
        assertThat(workspace.resolve("sub/ran-creates")).doesNotExist();
        assertThat(workspace.resolve("sub/ran-removes")).doesNotExist();
        assertThat(workspace.resolve("ran-creates-ok")).exists();
        assertThat(workspace.resolve("sub/ran-removes-ok")).exists();
        var hidden = run.task("hidden");
        assertThat(hidden.stdout()).isEmpty();
        assertThat(hidden.stderr()).isEmpty();
        assertThat(hidden.outputs()).containsEntry("value", "secret");
        assertThat(run.console()).doesNotContain("top secret", "secret err");
        assertThat(Files.readString(workspace.resolve("value.txt"))).isEqualTo("secret");
    }

    @Test
    void rejectsChdirOutsideWorkspaceAsTaskFailure() throws Exception {
        var run = run(yaml("shell/invalid-chdir.yaml"));

        assertThat(run.result().state()).isEqualTo(DagRun.RunState.FAILED);
        var escape = run.task("escape");
        assertThat(escape.outcome()).isEqualTo(TaskOutcome.FAILED);
        assertThat(escape.attempts()).isOne();
        assertThat(run.node("escape").error()).hasMessageContaining("args.chdir");
        assertThat(run.node("child").state()).isEqualTo(DagRun.NodeState.SKIPPED);
        assertThat(run.task("independent").outcome()).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(workspace.resolve("outside-ran")).doesNotExist();
    }
}
