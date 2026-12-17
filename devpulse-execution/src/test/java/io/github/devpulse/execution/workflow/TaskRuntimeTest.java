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

class TaskRuntimeTest {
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
    void handlesNonzeroExitAndPassesOutputsThroughAnIndirectRegister() throws Exception {
        Files.createDirectory(workspace.resolve("out"));
        var run =
                run(
                        """
                        vars: {tag: "a b"}
                        tasks:
                          - id: probe
                            args: {chdir: out}
                            environment: {TAG: "{{ tag }}"}
                            shell: |
                              printf 'tag=%s\\n' "$TAG" >> "$DEVPULSE_OUTPUT"
                              printf x >> count
                              exit 1
                            failed_when: result.rc > 1
                            outputs: [tag]
                            retries: 3
                            register: saved
                          - {id: middle, needs: [probe], fail: unwanted, when: false, register: skipped}
                          - id: check
                            needs: [middle]
                            assert:
                              that: skipped.skipped and saved.rc == 1 and saved.outputs.tag == 'a b'
                        """);
        assertThat(run.state()).isEqualTo(DagRun.RunState.SUCCESS);
        assertThat(run.result(WorkflowPlan.key("middle")).skipped()).isTrue();
        assertThat(run.result(WorkflowPlan.key("probe")).attempts()).isOne();
        assertThat(Files.readString(workspace.resolve("out/count"))).isEqualTo("x");
    }

    @Test
    void retriesWithinEachItemAndNeverSchedulesExtraNodes() throws Exception {
        var run =
                run(
                        """
                        tasks:
                          - id: build
                            loop: [one, skip, three]
                            when: item != 'skip'
                            shell: echo "{{ item }}" >> trace
                            retries: 3
                            until: result.attempts == loop.index
                            register: builds
                          - id: check
                            needs: [build]
                            assert: {that: builds.attempts == 4}
                        """);
        assertThat(run.state()).isEqualTo(DagRun.RunState.SUCCESS);
        assertThat(run.tasks()).hasSize(2);
        var build = WorkflowPlan.key("build");
        assertThat(run.task(build).attempts()).isOne();
        assertThat(run.result(build).results())
                .extracting(TaskResult::attempts)
                .containsExactly(1, 0, 3);
        assertThat(Files.readAllLines(workspace.resolve("trace")))
                .containsExactly("one", "three", "three", "three");
    }

    @Test
    void stopsOnFirstExhaustedItemAndContinuesIndependentBranch() throws Exception {
        var run =
                run(
                        """
                        tasks:
                          - id: probe
                            debug: "{{ item }}"
                            loop: [first, second, third]
                            retries: 2
                            until: item == 'first'
                          - {id: child, needs: [probe], debug: blocked}
                          - {id: independent, debug: ok}
                        """);
        var failure = (TaskRuntime.Failure) run.task(WorkflowPlan.key("probe")).error();
        assertThat(failure.result().results())
                .extracting(TaskResult::attempts)
                .containsExactly(1, 2);
        assertThat(run.state()).isEqualTo(DagRun.RunState.FAILED);
        assertThat(run.task(WorkflowPlan.key("child")).state()).isEqualTo(DagRun.NodeState.SKIPPED);
        assertThat(console.toString()).contains("ok", "second").doesNotContain("blocked", "third");
    }

    @Test
    void untilCannotUndoFailureAndExpressionsCannotBeIgnored() throws Exception {
        var run =
                run(
                        """
                        tasks:
                          - {id: explicit, fail: stop, retries: 3, until: true}
                          - {id: assertion, assert: {that: false, msg: nope}, retries: 2}
                          - {id: expression, shell: 'true', failed_when: missing, retries: 3}
                          - {id: syntax, debug: bad, when: '1 + 2'}
                          - {id: expired, shell: 'sleep 30', timeout: 100ms, failed_when: result.rc == 1}
                        """);
        assertThat(failure(run, "explicit").attempts()).isOne();
        assertThat(failure(run, "assertion").attempts()).isEqualTo(2);
        assertThat(failure(run, "expression").attempts()).isOne();
        assertThat(failure(run, "expression").rc()).isZero();
        assertThat(failure(run, "syntax").attempts()).isZero();
        assertThat(run.task(WorkflowPlan.key("syntax")).error()).hasMessageContaining("flow.yaml");
        assertThat(failure(run, "expired").rc()).isNull();
        assertThat(run.task(WorkflowPlan.key("expired")).error()).hasMessageContaining("exceeded");
    }

    private static TaskResult failure(DagRun.Result run, String id) {
        var node = run.task(WorkflowPlan.key(id));
        assertThat(node.state()).isEqualTo(DagRun.NodeState.FAILED);
        return ((TaskRuntime.Failure) node.error()).result();
    }
}
