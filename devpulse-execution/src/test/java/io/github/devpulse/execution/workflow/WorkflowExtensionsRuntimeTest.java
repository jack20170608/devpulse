package io.github.devpulse.execution.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.bash.BashShell;
import io.github.devpulse.core.dag.DagRun;
import io.github.devpulse.execution.RunService;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WorkflowExtensionsRuntimeTest {
    @TempDir Path workspace;
    private final StringWriter console = new StringWriter();

    private DagRun.Result run(String yaml) throws Exception {
        var plan = WorkflowConfiguration.load(workspace, Path.of("flow.yaml"), yaml).plan();
        return RunService.newRun(
                        plan,
                        BashShell.discover(),
                        workspace,
                        new PrintWriter(console),
                        null,
                        2,
                        event -> {})
                .execute();
    }

    @Test
    void commandRunsArgvWithoutShellAndSupportsLoopControl() throws Exception {
        var run =
                run(
                        """
                        tasks:
                          - id: cmd
                            command: ["printf", "hello"]
                          - id: text
                            command: "printf 'a b'"
                          - id: loop
                            loop: [a, b]
                            loop_control: {index_var: i, label: "item-{{ i }}"}
                            command: ["printf", "%s", "{{ i }}{{ item }}"]
                            register: looped
                        """);
        assertThat(run.state()).isEqualTo(DagRun.RunState.SUCCESS);
        assertThat(run.result(WorkflowPlan.key("cmd")).stdout()).isEqualTo("hello");
        assertThat(run.result(WorkflowPlan.key("text")).stdout()).isEqualTo("a b");
        assertThat(run.result(WorkflowPlan.key("loop")).results())
                .extracting(TaskResult::stdout)
                .containsExactly("0a", "1b");
        assertThat(console.toString()).contains("item-1");
    }

    @Test
    void createsAndRemovesSkipBeforeExecution() throws Exception {
        Files.writeString(workspace.resolve("present"), "x");
        var run =
                run(
                        """
                        tasks:
                          - id: created
                            shell: touch unexpected
                            args: {creates: present}
                          - id: removed
                            shell: touch unexpected
                            args: {removes: absent}
                        """);
        assertThat(run.state()).isEqualTo(DagRun.RunState.SUCCESS);
        assertThat(run.result(WorkflowPlan.key("created")).skipped()).isTrue();
        assertThat(run.result(WorkflowPlan.key("removed")).skipped()).isTrue();
        assertThat(workspace.resolve("unexpected")).doesNotExist();
    }

    @Test
    void noLogSuppressesOutputAndMetaNoopSucceeds() throws Exception {
        var run =
                run(
                        """
                        tasks:
                          - {id: hidden, shell: 'printf secret', no_log: true}
                          - {id: meta, meta: flush_handlers}
                        """);
        assertThat(run.state()).isEqualTo(DagRun.RunState.SUCCESS);
        assertThat(run.result(WorkflowPlan.key("hidden")).stdout()).isEmpty();
        assertThat(console.toString()).doesNotContain("secret");
    }

    @Test
    void metaEndPlaySkipsTheRestOfTheRunAsSuccess() throws Exception {
        var run =
                run(
                        """
                        tasks:
                          - {id: first, debug: first}
                          - {id: stop, needs: [first], meta: end_play}
                          - {id: after, needs: [stop], debug: after}
                        """);
        assertThat(run.state()).isEqualTo(DagRun.RunState.SUCCESS);
        assertThat(run.task(WorkflowPlan.key("after")).state()).isEqualTo(DagRun.NodeState.SKIPPED);
    }
}
