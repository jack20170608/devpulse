package io.github.devpulse.server;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.server.api.RunResource;
import io.github.devpulse.server.config.AppConfig;
import io.github.devpulse.server.json.Json;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RunCancellationTest {
    @Test
    void cancellingARunningWorkflowStopsItAndIsIdempotent(@TempDir Path directory)
            throws Exception {
        var workflow = directory.resolve("build.yaml");
        Files.writeString(
                workflow,
                """
                name: Build
                tasks:
                  - id: build
                    shell: "echo started; while :; do :; done"
                """);
        var settings = AppConfig.embedded(directory.resolve("server.json"), directory);
        try (var running = ServerBootstrap.start(ServerContext.open(settings))) {
            var client = HttpClient.newHttpClient();
            var base = "http://127.0.0.1:" + running.port();
            var payload =
                    Json.toJson(
                            new RunResource.Submit(
                                    directory.toString(), workflow.toString(), 1, null));
            var submitted = request(client, base + "/api/runs", payload);
            assertThat(submitted.statusCode()).isEqualTo(202);
            var id = Json.parse(submitted.body()).get("runId").asString();
            var deadline = System.nanoTime() + 15_000_000_000L;
            while (!request(client, base + "/api/runs/" + id + "/logs/build", null)
                            .body()
                            .contains("started")
                    && System.nanoTime() < deadline) {
                Thread.sleep(100);
            }
            assertThat(request(client, base + "/api/runs/" + id + "/logs/build", null).body())
                    .contains("started");
            assertThat(request(client, base + "/api/runs/" + id + "/console?offset=0", null).body())
                    .contains("started");
            assertThat(request(client, base + "/api/runs/" + id + "/completion", null).statusCode())
                    .isEqualTo(202);
            assertThat(request(client, base + "/api/runs/" + id + "/cancel", "").statusCode())
                    .isEqualTo(202);
            assertThat(request(client, base + "/api/runs/" + id + "/cancel", "").statusCode())
                    .isEqualTo(202);
            String state;
            do {
                Thread.sleep(100);
                state = request(client, base + "/api/runs/" + id, null).body();
            } while (state.contains("\"state\":\"RUNNING\"") && System.nanoTime() < deadline);
            assertThat(state)
                    .contains(
                            "\"state\":\"CANCELLED\"",
                            "\"outcome\":\"CANCELLED\"",
                            "\"attempts\":1");
            HttpResponse<String> completion;
            do {
                completion = request(client, base + "/api/runs/" + id + "/completion", null);
                if (completion.statusCode() == 202) {
                    Thread.sleep(100);
                }
            } while (completion.statusCode() == 202 && System.nanoTime() < deadline);
            assertThat(completion.statusCode()).isEqualTo(200);
            assertThat(Json.fromJson(completion.body(), RunResource.Completion.class).errorCode())
                    .isEqualTo("INTERRUPTED");
            assertThat(request(client, base + "/api/runs/" + id + "/cancel", "").statusCode())
                    .isEqualTo(202);
            assertThat(request(client, base + "/api/runs/missing/cancel", "").statusCode())
                    .isEqualTo(404);
        }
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
