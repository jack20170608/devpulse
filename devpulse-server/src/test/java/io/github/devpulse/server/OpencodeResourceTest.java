package io.github.devpulse.server;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.server.config.ServerSettings;
import io.github.devpulse.server.json.Json;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class OpencodeResourceTest {
    @Test
    void exposesStatusAndSwitchesMode(@TempDir Path directory) throws Exception {
        var context =
                ServerContext.open(
                        new ServerSettings(
                                "127.0.0.1", 0, directory.resolve("server.json"), directory));
        try (var server = ServerBootstrap.start(context, true)) {
            var client = HttpClient.newHttpClient();
            var status = get(client, server.port(), "/api/opencode/status");
            assertThat(Json.parse(status).path("mode").asText()).isEqualTo("direct");

            var mode = post(client, server.port(), "/api/opencode/mode", "{\"mode\":\"bridge\"}");
            assertThat(Json.parse(mode).path("mode").asText()).isEqualTo("bridge");
        }
    }

    private static String get(HttpClient client, int port, String path) throws Exception {
        var request =
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                        .header("X-Devpulse-Client", "test")
                        .GET()
                        .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString()).body();
    }

    private static String post(HttpClient client, int port, String path, String body)
            throws Exception {
        var request =
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                        .header("X-Devpulse-Client", "test")
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body))
                        .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString()).body();
    }
}
