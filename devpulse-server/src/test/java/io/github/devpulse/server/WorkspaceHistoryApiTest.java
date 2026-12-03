package io.github.devpulse.server;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.server.api.RunResource;
import io.github.devpulse.server.config.ServerSettings;
import io.github.devpulse.server.json.Json;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WorkspaceHistoryApiTest {
    @Test
    void historyIsScopedToOneWorkspaceAndPlanCanBeRetrieved(@TempDir Path directory)
            throws Exception {
        var first = Files.createDirectory(directory.resolve("first"));
        var second = Files.createDirectory(directory.resolve("second"));
        var firstWorkflow = workflow(first);
        var secondWorkflow = workflow(second);
        var settings =
                new ServerSettings("127.0.0.1", 0, directory.resolve("server.json"), directory);
        try (var running = ServerBootstrap.start(ServerContext.open(settings))) {
            var client = HttpClient.newHttpClient();
            var base = "http://127.0.0.1:" + running.port();
            var firstId = submit(client, base, first, firstWorkflow);
            var secondId = submit(client, base, second, secondWorkflow);
            var encoded = URLEncoder.encode(first.toString(), StandardCharsets.UTF_8);
            var history = get(client, base + "/api/runs/history?directory=" + encoded);
            assertThat(history.statusCode()).isEqualTo(200);
            assertThat(history.body()).contains(firstId).doesNotContain(secondId);
            var plan = get(client, base + "/api/runs/" + firstId + "/plan");
            assertThat(plan.statusCode()).isEqualTo(200);
            assertThat(plan.body()).contains("\"target\":\"build\"").contains("\"build\"");
            assertThat(get(client, base + "/api/runs/history").statusCode()).isEqualTo(400);
        }
    }

    private static Path workflow(Path directory) throws Exception {
        var file = directory.resolve("build.yaml");
        Files.writeString(
                file,
                """
                name: Build
                tasks:
                  - id: build
                    spec:
                      run: "echo hello"
                """);
        return file;
    }

    private static String submit(HttpClient client, String base, Path directory, Path file)
            throws Exception {
        var request =
                HttpRequest.newBuilder(URI.create(base + "/api/runs"))
                        .header("X-Devpulse-Client", "test")
                        .header("Content-Type", "application/json")
                        .POST(
                                HttpRequest.BodyPublishers.ofString(
                                        Json.toJson(
                                                new RunResource.Submit(
                                                        directory.toString(),
                                                        file.toString(),
                                                        1,
                                                        null))))
                        .build();
        var response = client.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(202);
        return Json.parse(response.body()).get("runId").asString();
    }

    private static HttpResponse<String> get(HttpClient client, String url) throws Exception {
        var request =
                HttpRequest.newBuilder(URI.create(url)).header("X-Devpulse-Client", "test").build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
