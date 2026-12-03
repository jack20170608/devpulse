package io.github.devpulse.execution;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.core.dag.DagGraph;
import io.github.devpulse.core.dag.TaskKey;
import io.github.devpulse.storage.jdbi.JdbiRunStore;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RunHistoryWriteTest {
    @TempDir Path workspace;
    private JdbiRunStore store;

    @BeforeEach
    void openStore() throws IOException {
        store = JdbiRunStore.open(workspace.resolve("central"));
        store.migrate();
    }

    @AfterEach
    void closeStore() throws IOException {
        store.close();
    }

    @Test
    void recordsTheWorkflowIdentityOfTheRun() throws IOException {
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
        try (var writer =
                new RunHistory(workspace, store).begin("build", graph.build(), 1, manifest)) {
            id = writer.id();
            writer.ended(RunHistory.State.SUCCESS);
        }

        var run = store.run(id).orElseThrow();
        assertThat(run.workflowId()).isEqualTo("build");
        assertThat(run.workflowPath()).isEqualTo(".workflow/build.yaml");
        assertThat(run.workflowRevision()).isEqualTo(3);
        assertThat(run.workflowHash()).isEqualTo("content-hash");
        assertThat(new RunHistory(workspace, store).plan(id).workflow()).isEqualTo(workflow);
    }

    @Test
    void writesTheTranscriptAndEventsToSeparateFiles() throws IOException {
        Files.createDirectories(workspace.resolve(".devpulse"));
        var graph = DagGraph.builder();
        graph.node(TaskKey.of("build", Integer.class), List.of());
        String id;
        try (var writer = new RunHistory(workspace, store).begin("build", graph.build(), 1)) {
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

        var task = new RunHistory(workspace, store).get(id).snapshot().tasks().getFirst();
        var logs = workspace.resolve(".devpulse").resolve("runs").resolve(id).resolve("logs");
        assertThat(Files.readString(logs.resolve(task.id() + ".log")))
                .isEqualTo("hello from bash\n");
        var events = Files.readString(logs.resolve(task.id() + ".events.log"));
        assertThat(events).contains("INFO Started.").contains("ERROR Finished with exit code 1.");
        assertThat(events).doesNotContain("hello from bash");
    }
}
