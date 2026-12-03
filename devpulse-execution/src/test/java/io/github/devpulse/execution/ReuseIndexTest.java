package io.github.devpulse.execution;

import static org.assertj.core.api.Assertions.assertThat;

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
 * Guards the reuse index: a successful node is published under its fingerprint, and a failed one is
 * not, because the index is what a later cached run consults.
 */
class ReuseIndexTest {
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

    private RunHistory.Writer begin() throws IOException {
        var graph = DagGraph.builder();
        graph.node(TaskKey.of("build", Integer.class), List.<TaskKey<?>>of());
        graph.node(TaskKey.of("test", ProcessHandle.class), List.<TaskKey<?>>of());
        return new RunHistory(directory, store).begin("dev", graph.build(), 1);
    }

    @Test
    void publishesASuccessfulNode() throws IOException {
        try (var history = begin()) {
            history.started("build");
            history.completed("build", RunHistory.State.SUCCESS, 0, null, Instant.now());
            history.ended(RunHistory.State.SUCCESS);

            RunService.recordReuse(history, Map.of("build", "fp-build"));

            var found =
                    history.store()
                            .successfulResult(history.workspaceId(), "build", "fp-build", "")
                            .orElseThrow();
            assertThat(found.runId()).isEqualTo(history.id());
        }
    }

    @Test
    void ignoresAFailedNode() throws IOException {
        try (var history = begin()) {
            history.started("build");
            history.completed("build", RunHistory.State.FAILED, 3, "boom", Instant.now());
            history.ended(RunHistory.State.FAILED);

            RunService.recordReuse(history, Map.of("build", "fp-build"));

            assertThat(
                            history.store()
                                    .successfulResult(
                                            history.workspaceId(), "build", "fp-build", ""))
                    .isEmpty();
        }
    }

    @Test
    void ignoresANodeWithNoFingerprint() throws IOException {
        try (var history = begin()) {
            history.started("build");
            history.completed("build", RunHistory.State.SUCCESS, 0, null, Instant.now());
            history.ended(RunHistory.State.SUCCESS);

            RunService.recordReuse(history, Map.of());

            assertThat(
                            history.store()
                                    .successfulResult(
                                            history.workspaceId(), "build", "fp-build", ""))
                    .isEmpty();
        }
    }
}
