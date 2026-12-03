package io.github.devpulse.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.devpulse.core.dag.DagGraph;
import io.github.devpulse.core.dag.TaskKey;
import io.github.devpulse.storage.jdbi.JdbiRunStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SharedRunHistoryTest {
    @Test
    void isolatesWorkspacesInTheSharedStore(@TempDir Path directory) throws Exception {
        var first = Files.createDirectory(directory.resolve("first"));
        var second = Files.createDirectory(directory.resolve("second"));
        try (var store = JdbiRunStore.open("jdbc:h2:mem:shared-history;DB_CLOSE_DELAY=-1")) {
            store.migrate();
            var history = new RunHistory(first, store);
            var graph = DagGraph.builder();
            graph.node(TaskKey.of("build", Integer.class), List.of());
            String id;
            try (var writer = history.begin("dev", graph.build(), 1)) {
                id = writer.id();
                writer.ended(RunHistory.State.SUCCESS);
            }

            var other = new RunHistory(second, store);
            assertThat(history.get(id).snapshot().id()).isEqualTo(id);
            assertThat(other.list()).isEmpty();
            assertThat(other.latest()).isEmpty();
            assertThatThrownBy(() -> other.get(id)).hasMessageContaining("Run not found");
        }
    }
}
