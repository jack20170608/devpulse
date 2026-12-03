package io.github.devpulse.server;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.server.api.RunResource;
import io.github.devpulse.server.config.ServerSettings;
import io.github.devpulse.server.json.Json;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RunSubmissionApiTest {
    @Test
    void cancellationBeforeStartPreventsExecution(@TempDir Path directory) throws Exception {
        var workflow = workflow(directory);
        var context = context(directory);
        try (var running = ServerBootstrap.start(context)) {
            var client = HttpClient.newHttpClient();
            var base = "http://127.0.0.1:" + running.port() + "/api/runs/submissions";
            var id = reserve(client, base, directory, workflow);
            assertThat(request(client, base + "/" + id + "/cancel", "").statusCode())
                    .isEqualTo(202);
            assertThat(request(client, base + "/" + id + "/start", "").statusCode()).isEqualTo(202);
            var status = status(client, base, id);
            assertThat(status.state()).isEqualTo("CANCELLED");
            assertThat(status.runId()).isNull();
            assertThat(context.store().runs(null, 10)).isEmpty();
        }
    }

    @Test
    void cancellationDuringStartupStopsTheRun(@TempDir Path directory) throws Exception {
        var workflow = workflow(directory);
        var context = context(directory);
        try (var running = ServerBootstrap.start(context)) {
            var client = HttpClient.newHttpClient();
            var base = "http://127.0.0.1:" + running.port() + "/api/runs/submissions";
            var id = reserve(client, base, directory, workflow);
            assertThat(request(client, base + "/" + id + "/start", "").statusCode()).isEqualTo(202);
            assertThat(request(client, base + "/" + id + "/cancel", "").statusCode())
                    .isEqualTo(202);
            var deadline = System.nanoTime() + 15_000_000_000L;
            RunResource.SubmissionStatus status;
            do {
                status = status(client, base, id);
                if (status.state().equals("STARTING")) {
                    Thread.sleep(50);
                }
            } while (status.state().equals("STARTING") && System.nanoTime() < deadline);
            assertThat(status.state()).isEqualTo("CANCELLED");
            if (status.runId() != null) {
                String state;
                do {
                    state = context.store().run(status.runId()).orElseThrow().state();
                    if (state.equals("RUNNING")) {
                        Thread.sleep(50);
                    }
                } while (state.equals("RUNNING") && System.nanoTime() < deadline);
                assertThat(state).isEqualTo("CANCELLED");
            } else {
                assertThat(context.store().runs(null, 10)).isEmpty();
            }
        }
    }

    private static Path workflow(Path directory) throws Exception {
        var workflow = directory.resolve("build.yaml");
        Files.writeString(
                workflow,
                """
                name: Build
                tasks:
                  - id: build
                    spec:
                      run: "while :; do :; done"
                """);
        return workflow;
    }

    private static ServerContext context(Path directory) throws Exception {
        return ServerContext.open(
                new ServerSettings("127.0.0.1", 0, directory.resolve("server.json"), directory));
    }

    private static String reserve(HttpClient client, String base, Path directory, Path workflow)
            throws Exception {
        var response =
                request(
                        client,
                        base,
                        Json.toJson(
                                new RunResource.Submit(
                                        directory.toString(), workflow.toString(), 1, null)));
        assertThat(response.statusCode()).isEqualTo(201);
        return Json.fromJson(response.body(), RunResource.Reserved.class).submissionId();
    }

    private static RunResource.SubmissionStatus status(HttpClient client, String base, String id)
            throws Exception {
        return Json.fromJson(
                request(client, base + "/" + id, null).body(), RunResource.SubmissionStatus.class);
    }

    private static HttpResponse<String> request(HttpClient client, String url, String body)
            throws Exception {
        var builder = HttpRequest.newBuilder(URI.create(url)).header("X-Devpulse-Client", "test");
        if (body != null) {
            builder.header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body));
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
}
