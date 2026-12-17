package io.github.devpulse.execution;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.bash.BashShell;
import io.github.devpulse.execution.workflow.TaskResult;
import io.github.devpulse.execution.workflow.WorkflowConfiguration;
import io.github.devpulse.storage.jdbi.JdbiRunStore;
import java.io.PrintWriter;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WorkflowRecordingTest {
    @TempDir Path workspace;

    private RunService.Outcome run(String yaml) throws Exception {
        var plan = WorkflowConfiguration.load(workspace, Path.of("flow.yaml"), yaml).plan();
        try (var store = JdbiRunStore.open(workspace.resolve("central"))) {
            store.migrate();
            return RunService.execute(
                    BashShell.discover(),
                    workspace,
                    "flow",
                    null,
                    plan,
                    3,
                    new PrintWriter(Writer.nullWriter()),
                    id -> {},
                    workspace.resolve("runs"),
                    store,
                    RunService.Reuse.NONE);
        }
    }

    private RunHistory.Snapshot read(String id) throws Exception {
        try (var store = JdbiRunStore.open(workspace.resolve("central"))) {
            store.migrate();
            var history = new RunHistory(workspace, workspace.resolve("runs"), store);
            var detail = history.get(id).snapshot();
            var list = history.list().getFirst().snapshot();
            assertThat(list.tasks())
                    .extracting(RunHistory.TaskState::outcome)
                    .containsExactlyElementsOf(
                            detail.tasks().stream().map(RunHistory.TaskState::outcome).toList());
            assertThat(list.tasks()).allMatch(task -> task.result() == null);
            return detail;
        }
    }

    @Test
    void distinguishesConditionalSkipsFromBlockedBranchesAfterReopening() throws Exception {
        var run =
                run(
                        """
                        tasks:
                          - id: service
                            when: false
                            daemon: {run: unused, ready: {cmd: unused}}
                            register: service
                          - {id: bridge, needs: [service], debug: ok}
                          - id: batch
                            needs: [bridge]
                            loop: [1, 2, 3]
                            when: service.skipped and item != 2
                            shell: printf '{{ item }}'
                          - {id: bad, shell: 'exit 8', retries: 3}
                          - {id: blocked, needs: [bad], debug: unused}
                        """);
        assertThat(run.result())
                .isEqualTo(
                        new WorkflowRun.Result(
                                RunHistory.State.FAILED, 2, 1, 2, WorkflowRun.DaemonOutcome.NONE));
        var snapshot = read(run.runId());
        assertThat(snapshot.tasks()).hasSize(5);
        var service = task(snapshot, "service");
        assertThat(service.skipReason()).isEqualTo(TaskResult.SkipReason.CONDITION_FALSE);
        assertThat(service.daemonHealth()).isNull();
        assertThat(service.attempts()).isZero();
        assertThat(task(snapshot, "blocked").skipReason())
                .isEqualTo(TaskResult.SkipReason.DEPENDENCY_FAILED);
        assertThat(task(snapshot, "bad").attempts()).isEqualTo(3);
        assertThat(task(snapshot, "bad").exitCode()).isEqualTo(8);
        assertThat(task(snapshot, "bad").error()).contains("code 8");
        var batch = task(snapshot, "batch");
        assertThat(batch.attempts()).isEqualTo(2);
        assertThat(batch.result().results())
                .extracting(TaskResult::stdout)
                .containsExactly("1", "", "3");
        assertThat(batch.result().results().get(1).skipped()).isTrue();
    }

    private static RunHistory.TaskState task(RunHistory.Snapshot snapshot, String id) {
        return snapshot.tasks().stream()
                .filter(task -> task.name().equals(id))
                .findFirst()
                .orElseThrow();
    }

    @Test
    void executesReleaseExampleWithLocalBuildTargets() throws Exception {
        var design = Files.readString(Path.of("../docs/design/workflow-language.md"));
        var yaml = design.split("### 8\\. ")[1].split("```yaml\\R")[1].split("```")[0];
        Files.writeString(
                workspace.resolve("Makefile"), "build:\n\t@echo built\ntest:\n\t@echo $(TARGET)\n");
        var run = run(yaml);
        assertThat(run.result().succeeded()).isEqualTo(4);
        var snapshot = read(run.runId());
        assertThat(task(snapshot, "test").result().results())
                .extracting(TaskResult::item)
                .containsExactly("api", "web");
        assertThat(task(snapshot, "prepare").outputs()).containsEntry("version", "1.2.3");
    }

    @Test
    void runsBundledInspection() throws Exception {
        var run = run(Files.readString(Path.of("../.workflow/ops-inspection.yaml")));
        assertThat(run.result().state()).isEqualTo(RunHistory.State.SUCCESS);
        assertThat(run.result().succeeded()).isEqualTo(20);
        var snapshot = read(run.runId());
        assertThat(snapshot.tasks()).hasSize(20);
        assertThat(task(snapshot, "inspection-report").outputs())
                .isEqualTo(Map.of("severity", "WARN", "warnings", "1", "critical", "0"));
    }
}
