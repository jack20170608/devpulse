package io.github.devpulse.execution;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.core.dag.DagGraph;
import io.github.devpulse.core.dag.TaskKey;
import io.github.devpulse.storage.jdbi.JdbiRunStore;
import io.github.devpulse.storage.model.RunRecord;
import io.github.devpulse.storage.model.TaskRecord;
import io.github.devpulse.storage.model.WorkspaceRecord;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Guards the history reads: callers that show only the latest run must not pay for observing the
 * whole history, and a full listing must still return every run with its tasks in one pass.
 */
class RunHistoryTest {
    private static final Instant BASE = Instant.parse("2026-11-20T00:00:00Z");

    @Test
    void latestIsEmptyWhenNoRunWasRecorded(@TempDir Path workspace) throws IOException {
        Files.createDirectories(workspace.resolve(".devpulse"));

        assertThat(new RunHistory(workspace).latest()).isEmpty();
    }

    @Test
    void latestReturnsTheNewestRun(@TempDir Path workspace) throws IOException {
        record(workspace, "older", BASE, List.of());
        record(workspace, "newer", BASE.plusSeconds(60), List.of());

        var latest = new RunHistory(workspace).latest();

        assertThat(latest).isPresent();
        assertThat(latest.orElseThrow().snapshot().id()).isEqualTo("newer");
    }

    @Test
    void listReturnsEveryRunNewestFirstWithItsTasks(@TempDir Path workspace) throws IOException {
        record(workspace, "older", BASE, List.of(task("older", "build", List.of())));
        record(
                workspace,
                "newer",
                BASE.plusSeconds(60),
                List.of(
                        task("newer", "build", List.of()),
                        task("newer", "test", List.of("build"))));

        var list = new RunHistory(workspace).list();

        assertThat(list).extracting(item -> item.snapshot().id()).containsExactly("newer", "older");
        assertThat(list.getFirst().snapshot().tasks())
                .anySatisfy(state -> assertThat(state.needs()).containsExactly("build"));
        assertThat(list.getFirst().snapshot().tasks()).hasSize(2);
    }

    @Test
    void recordsTheWorkflowIdentityOfTheRun(@TempDir Path workspace) throws IOException {
        Files.createDirectories(workspace.resolve(".devpulse"));
        var workflow =
                new PlanManifest.WorkflowRef("build", ".workflow/build.yaml", 3, "content-hash");
        var manifest =
                new PlanManifest(
                        "build",
                        workspace.toString(),
                        1,
                        "/bin/bash",
                        "0.1.5",
                        null,
                        Map.of("build", new PlanManifest.Node("build", "fp-build", List.of())),
                        workflow);
        var graph = DagGraph.builder();
        graph.node(TaskKey.of("build", Integer.class), List.of());
        String id;
        try (var writer = new RunHistory(workspace).begin("build", graph.build(), 1, manifest)) {
            id = writer.id();
            writer.ended(RunHistory.State.SUCCESS);
        }

        try (var store = JdbiRunStore.open(workspace.resolve(".devpulse").resolve("state"))) {
            store.migrate();
            var run = store.run(id).orElseThrow();
            assertThat(run.workflowId()).isEqualTo("build");
            assertThat(run.workflowPath()).isEqualTo(".workflow/build.yaml");
            assertThat(run.workflowRevision()).isEqualTo(3);
            assertThat(run.workflowHash()).isEqualTo("content-hash");
        }
        assertThat(new RunHistory(workspace).plan(id).workflow()).isEqualTo(workflow);
    }

    @Test
    void writesTheTranscriptAndEventsToSeparateFiles(@TempDir Path workspace) throws IOException {
        Files.createDirectories(workspace.resolve(".devpulse"));
        var graph = DagGraph.builder();
        graph.node(TaskKey.of("build", Integer.class), List.of());
        String id;
        try (var writer = new RunHistory(workspace).begin("build", graph.build(), 1)) {
            id = writer.id();
            writer.started("build");
            try (var log = writer.openLog("build", false)) {
                log.transcript().write("hello from bash\n");
                log.transcript().flush();
                log.event("INFO", "Started.");
                log.event("ERROR", "Finished with exit code 1.");
            }
            writer.completed("build", RunHistory.State.FAILED, 1, "exit 1", Instant.now());
            writer.ended(RunHistory.State.FAILED);
        }

        var task = new RunHistory(workspace).get(id).snapshot().tasks().getFirst();
        var logs = workspace.resolve(".devpulse").resolve("runs").resolve(id).resolve("logs");
        assertThat(Files.readString(logs.resolve(task.id() + ".log")))
                .isEqualTo("hello from bash\n");
        var events = Files.readString(logs.resolve(task.id() + ".events.log"));
        assertThat(events).contains("INFO Started.").contains("ERROR Finished with exit code 1.");
        assertThat(events).doesNotContain("hello from bash");
    }

    private static TaskRecord task(String runId, String name, List<String> needs) {
        return new TaskRecord(
                runId,
                name,
                name + "-id",
                0,
                "fp-" + name,
                "SUCCESS",
                0,
                null,
                null,
                BASE,
                BASE.plusSeconds(1),
                "logs/" + name + ".log",
                null,
                needs);
    }

    private static void record(Path workspace, String id, Instant startedAt, List<TaskRecord> tasks)
            throws IOException {
        Files.createDirectories(workspace.resolve(".devpulse"));
        try (var store = JdbiRunStore.open(workspace.resolve(".devpulse").resolve("state"))) {
            store.migrate();
            store.begin(
                    new WorkspaceRecord(
                            "proj", workspace.toString(), "workspace", startedAt, startedAt),
                    new RunRecord(
                            id,
                            "proj",
                            "dev",
                            1,
                            "SUCCESS",
                            null,
                            startedAt,
                            startedAt,
                            startedAt.plusSeconds(1),
                            1234L,
                            startedAt,
                            null,
                            "/bin/bash",
                            "0.1.5",
                            null),
                    tasks);
        }
    }
}
