package io.github.devpulse.server;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.core.dag.DagGraph;
import io.github.devpulse.core.dag.TaskKey;
import io.github.devpulse.execution.RunHistory;
import io.github.devpulse.server.config.ServerSettings;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RunListResilienceTest {
    @Test
    void skipsRunsWhoseWorkspaceWasRemoved(@TempDir Path directory) throws Exception {
        var settings =
                new ServerSettings(
                        "127.0.0.1",
                        0,
                        directory.resolve("server.json"),
                        directory,
                        directory.resolve("server.mv.db"));
        var context = ServerContext.open(settings);
        try (var running = ServerBootstrap.start(context)) {
            var runWorkspace = Files.createDirectory(directory.resolve("run-workspace"));
            var graph = DagGraph.builder();
            graph.node(TaskKey.of("build", Integer.class), List.of());
            String runId;
            try (var writer =
                    new RunHistory(runWorkspace, context.store())
                            .begin("build", graph.build(), 1)) {
                runId = writer.id();
                writer.started("build");
                writer.completed("build", RunHistory.State.SUCCESS, 0, null, Instant.now());
                writer.ended(RunHistory.State.SUCCESS);
            }
            deleteRecursively(runWorkspace);

            var response =
                    HttpClient.newHttpClient()
                            .send(
                                    HttpRequest.newBuilder(
                                                    URI.create(
                                                            "http://127.0.0.1:"
                                                                    + running.port()
                                                                    + "/api/runs"))
                                            .header("X-Devpulse-Client", "test")
                                            .GET()
                                            .build(),
                                    HttpResponse.BodyHandlers.ofString());

            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(response.body()).doesNotContain(runId);
        }
    }

    private static void deleteRecursively(Path root) throws Exception {
        try (var paths = Files.walk(root)) {
            for (var path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        }
    }
}
