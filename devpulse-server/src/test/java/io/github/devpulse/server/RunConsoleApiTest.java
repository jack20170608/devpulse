package io.github.devpulse.server;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.server.api.RunResource;
import io.github.devpulse.server.config.ServerSettings;
import io.github.devpulse.server.json.Json;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RunConsoleApiTest {
    @Test
    void completionAndConsoleAreAvailableAfterExecution(@TempDir Path directory) throws Exception {
        var workflow = directory.resolve("build.yaml");
        Files.writeString(
                workflow,
                """
                name: Build
                tasks:
                  - id: build
                    spec:
                      run: "echo hello"
                """);
        var settings =
                new ServerSettings("127.0.0.1", 0, directory.resolve("server.json"), directory);
        try (var running = ServerBootstrap.start(ServerContext.open(settings))) {
            var client = HttpClient.newHttpClient();
            var base = "http://127.0.0.1:" + running.port() + "/api/runs";
            var submitted =
                    request(
                            client,
                            base,
                            Json.toJson(
                                    new RunResource.Submit(
                                            directory.toString(), workflow.toString(), 1, null)));
            assertThat(submitted.statusCode()).isEqualTo(202);
            var id = Json.parse(submitted.body()).get("runId").asString();
            var deadline = System.nanoTime() + 15_000_000_000L;
            HttpResponse<String> completion;
            do {
                completion = request(client, base + "/" + id + "/completion", null);
                if (completion.statusCode() == 202) {
                    Thread.sleep(50);
                }
            } while (completion.statusCode() == 202 && System.nanoTime() < deadline);
            assertThat(completion.statusCode()).isEqualTo(200);
            var result = Json.fromJson(completion.body(), RunResource.Completion.class);
            assertThat(result.errorCode()).isNull();
            assertThat(result.result().state().name()).isEqualTo("SUCCESS");

            var console = request(client, base + "/" + id + "/console?offset=0", null);
            assertThat(console.statusCode()).isEqualTo(200);
            assertThat(Json.fromJson(console.body(), RunResource.ConsoleChunk.class).text())
                    .contains("hello");

            var path =
                    directory
                            .resolve(".devpulse")
                            .resolve("runs")
                            .resolve(id)
                            .resolve("console.log");
            var text = "a".repeat(65535) + "界" + "tail";
            Files.writeString(path, text, StandardCharsets.UTF_8);
            var first =
                    Json.fromJson(
                            request(client, base + "/" + id + "/console?offset=0", null).body(),
                            RunResource.ConsoleChunk.class);
            assertThat(first.nextOffset()).isEqualTo(65535);
            var second =
                    Json.fromJson(
                            request(
                                            client,
                                            base
                                                    + "/"
                                                    + id
                                                    + "/console?offset="
                                                    + first.nextOffset(),
                                            null)
                                    .body(),
                            RunResource.ConsoleChunk.class);
            assertThat(first.text() + second.text()).isEqualTo(text);
            assertThat(second.nextOffset()).isEqualTo(text.getBytes(StandardCharsets.UTF_8).length);

            var character = "界".getBytes(StandardCharsets.UTF_8);
            Files.write(path, new byte[] {character[0]});
            var partial =
                    Json.fromJson(
                            request(client, base + "/" + id + "/console?offset=0", null).body(),
                            RunResource.ConsoleChunk.class);
            assertThat(partial.text()).isEmpty();
            assertThat(partial.nextOffset()).isZero();
            Files.write(path, new byte[] {character[1], character[2]}, StandardOpenOption.APPEND);
            var completed =
                    Json.fromJson(
                            request(
                                            client,
                                            base
                                                    + "/"
                                                    + id
                                                    + "/console?offset="
                                                    + partial.nextOffset(),
                                            null)
                                    .body(),
                            RunResource.ConsoleChunk.class);
            assertThat(completed.text()).isEqualTo("界");
            assertThat(completed.nextOffset()).isEqualTo(3);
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
