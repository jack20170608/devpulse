package io.github.devpulse.cli;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.devpulse.core.dag.DagGraph;
import io.github.devpulse.core.dag.TaskKey;
import io.github.devpulse.execution.RunHistory;
import io.github.devpulse.server.ServerBootstrap;
import io.github.devpulse.server.ServerContext;
import io.github.devpulse.server.config.ServerSettings;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ServerHistoryTest {
    @Test
    void readsOnlyTheRequestedWorkspace(@TempDir Path directory) throws Exception {
        var first = Files.createDirectory(directory.resolve("first"));
        var second = Files.createDirectory(directory.resolve("second"));
        var settings =
                new ServerSettings("127.0.0.1", 0, directory.resolve("server.json"), directory);
        var context = ServerContext.open(settings);
        try (var running = ServerBootstrap.start(context)) {
            var graph = DagGraph.builder();
            graph.node(TaskKey.of("build", Integer.class), List.of());
            String id;
            try (var writer =
                    new RunHistory(first, context.store()).begin("dev", graph.build(), 1)) {
                id = writer.id();
                writer.ended(RunHistory.State.SUCCESS);
            }
            var firstHistory = new ServerHistory(first, running.port());
            var secondHistory = new ServerHistory(second, running.port());
            var globalHistory = new ServerHistory(null, running.port());
            assertThat(firstHistory.latest().orElseThrow().snapshot().id()).isEqualTo(id);
            assertThat(firstHistory.list()).hasSize(1);
            assertThat(firstHistory.get(id).snapshot().state()).isEqualTo(RunHistory.State.SUCCESS);
            assertThat(secondHistory.list()).isEmpty();
            assertThat(globalHistory.list())
                    .extracting(item -> item.snapshot().id())
                    .containsExactly(id);
            assertThat(globalHistory.get(id).snapshot().workspace())
                    .isEqualTo(first.toRealPath().toString());
            assertThatThrownBy(() -> secondHistory.get(id)).hasMessageContaining("Run not found");
            assertThatThrownBy(() -> firstHistory.get("invalid"))
                    .hasMessageContaining("Invalid run ID");
        }
    }
}
