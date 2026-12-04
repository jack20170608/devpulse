package io.github.devpulse.server;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.server.api.RunResource;
import io.github.devpulse.server.config.ServerSettings;
import io.github.devpulse.server.json.Json;
import io.github.devpulse.storage.jdbi.ContentHash;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RunSnapshotApiTest {
    @Test
    void reservationFreezesResolvedWorkflowAndContent(@TempDir Path directory) throws Exception {
        var workflows = Files.createDirectory(directory.resolve(".workflow"));
        var file = workflows.resolve("check.yaml");
        var original = "tasks:\n  - id: check\n    spec:\n      run: 'echo original > marker'\n";
        Files.writeString(file, original);
        var context =
                ServerContext.open(
                        new ServerSettings(
                                "127.0.0.1",
                                0,
                                directory.resolve("server.json"),
                                directory,
                                directory.resolve("server.mv.db")));
        try (var running = ServerBootstrap.start(context)) {
            var client = HttpClient.newHttpClient();
            var base = "http://127.0.0.1:" + running.port() + "/api/runs";
            var request =
                    new RunResource.Submit(
                            new RunResource.ExecutionContext(directory.toString()),
                            new RunResource.WorkflowSelection("auto", "check"),
                            1,
                            null);
            var reservation = post(client, base + "/submissions", Json.toJson(request));
            assertThat(reservation.statusCode()).isEqualTo(201);
            var id = Json.fromJson(reservation.body(), RunResource.Reserved.class).submissionId();
            Files.writeString(file, original.replace("original", "changed"));
            assertThat(post(client, base + "/submissions/" + id + "/start", "").statusCode())
                    .isEqualTo(202);

            var deadline = System.nanoTime() + 15_000_000_000L;
            RunResource.SubmissionStatus status;
            do {
                var response = get(client, base + "/submissions/" + id);
                status = Json.fromJson(response.body(), RunResource.SubmissionStatus.class);
                if (!status.state().equals("STARTED") && !status.state().equals("FAILED")) {
                    Thread.sleep(25);
                }
            } while (!status.state().equals("STARTED")
                    && !status.state().equals("FAILED")
                    && System.nanoTime() < deadline);
            assertThat(status.state()).isEqualTo("STARTED");
            var plan = Json.parse(get(client, base + "/" + status.runId() + "/plan").body());
            assertThat(plan.get("workflow").get("content").asText()).isEqualTo(original);
            assertThat(plan.get("workflow").get("hash").asText())
                    .isEqualTo(ContentHash.sha256(original));
            assertThat(plan.get("workflow").get("source").asText()).isEqualTo("project");
            while (!Files.exists(directory.resolve("marker")) && System.nanoTime() < deadline) {
                Thread.sleep(25);
            }
            assertThat(Files.readString(directory.resolve("marker")).trim()).isEqualTo("original");
        }
    }

    @Test
    void rejectsRelativeExecutionDirectory(@TempDir Path directory) throws Exception {
        var context =
                ServerContext.open(
                        new ServerSettings(
                                "127.0.0.1",
                                0,
                                directory.resolve("server.json"),
                                directory,
                                directory.resolve("server.mv.db")));
        try (var running = ServerBootstrap.start(context)) {
            var request =
                    new RunResource.Submit(
                            new RunResource.ExecutionContext("."),
                            new RunResource.WorkflowSelection("auto", "check"),
                            1,
                            null);
            var response =
                    post(
                            HttpClient.newHttpClient(),
                            "http://127.0.0.1:" + running.port() + "/api/runs",
                            Json.toJson(request));
            assertThat(response.statusCode()).isEqualTo(400);
        }
    }

    private static HttpResponse<String> get(HttpClient client, String url) throws Exception {
        return client.send(
                HttpRequest.newBuilder(URI.create(url))
                        .header("X-Devpulse-Client", "test")
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private static HttpResponse<String> post(HttpClient client, String url, String body)
            throws Exception {
        return client.send(
                HttpRequest.newBuilder(URI.create(url))
                        .header("X-Devpulse-Client", "test")
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }
}
