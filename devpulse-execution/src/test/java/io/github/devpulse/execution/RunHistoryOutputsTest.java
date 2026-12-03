package io.github.devpulse.execution;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.bash.BashResult;
import io.github.devpulse.core.dag.DagGraph;
import io.github.devpulse.core.dag.TaskKey;
import io.github.devpulse.storage.jdbi.JdbiRunStore;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Guards what a run record keeps about value passing: outputs, attempts, and the input digest that
 * keeps the reuse index from mixing results produced from different upstream outputs.
 */
class RunHistoryOutputsTest {
    @TempDir Path directory;
    private JdbiRunStore store;

    @BeforeEach
    void openStore() throws IOException {
        store = JdbiRunStore.open(directory.resolve("central"));
        store.migrate();
    }

    @AfterEach
    void closeStore() throws IOException {
        store.close();
    }

    private RunHistory.Writer begin(RunHistory history) throws IOException {
        var scan = TaskKey.of("scan", BashResult.class);
        var graph = DagGraph.builder();
        graph.node(scan, List.<TaskKey<?>>of());
        graph.node(TaskKey.of("use", BashResult.class), List.of(scan));
        return history.begin("dev", graph.build(), 1);
    }

    private static RunHistory.TaskState task(RunHistory.Snapshot snapshot, String name) {
        return snapshot.tasks().stream()
                .filter(t -> t.name().equals(name))
                .findFirst()
                .orElseThrow();
    }

    @Test
    void readsBackOutputsAttemptsAndInputDigest() throws IOException {
        var history = new RunHistory(directory, store);
        String id;
        try (var writer = begin(history)) {
            id = writer.id();
            writer.started("scan");
            writer.completed(
                    "scan",
                    RunHistory.State.SUCCESS,
                    0,
                    null,
                    Instant.now(),
                    2,
                    Map.of("id", "42"));
            writer.inputDigest("use", "digest-a");
            writer.started("use");
            writer.completed("use", RunHistory.State.SUCCESS, 0, null, Instant.now(), 1, Map.of());
            writer.ended(RunHistory.State.SUCCESS);
        }

        var detail = history.get(id).snapshot();
        assertThat(task(detail, "scan").outputs()).containsExactly(Map.entry("id", "42"));
        assertThat(task(detail, "scan").attempts()).isEqualTo(2);
        assertThat(task(detail, "use").inputDigest()).isEqualTo("digest-a");
        assertThat(task(detail, "use").outputs()).isEmpty();

        var listed = history.list().getFirst().snapshot();
        assertThat(task(listed, "scan").attempts()).isEqualTo(2);
        assertThat(task(listed, "scan").outputs()).isEmpty();
    }

    @Test
    void publishesReuseEntriesUnderTheInputDigest() throws IOException {
        var history = new RunHistory(directory, store);
        try (var writer = begin(history)) {
            writer.started("scan");
            writer.completed("scan", RunHistory.State.SUCCESS, 0, null, Instant.now());
            writer.inputDigest("use", "digest-a");
            writer.started("use");
            writer.completed("use", RunHistory.State.SUCCESS, 0, null, Instant.now());
            writer.ended(RunHistory.State.SUCCESS);

            RunService.recordReuse(writer, Map.of("scan", "fp-scan", "use", "fp-use"));

            var workspace = writer.workspaceId();
            assertThat(store.successfulResult(workspace, "scan", "fp-scan", "")).isPresent();
            assertThat(store.successfulResult(workspace, "use", "fp-use", "digest-a")).isPresent();
            assertThat(store.successfulResult(workspace, "use", "fp-use", "")).isEmpty();
            assertThat(store.successfulResult(workspace, "use", "fp-use", "digest-b")).isEmpty();
        }
    }
}
