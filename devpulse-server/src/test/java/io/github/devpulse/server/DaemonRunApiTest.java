package io.github.devpulse.server;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.bash.DaemonManager;
import io.github.devpulse.server.api.RunResource;
import io.github.devpulse.server.api.SystemResource;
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

class DaemonRunApiTest {
    @Test
    void daemonUsesCentralStoreAndCanBeInspectedAndStopped(@TempDir Path directory)
            throws Exception {
        var workflow = directory.resolve("daemon.yaml");
        Files.writeString(directory.resolve("marker"), "ready");
        // Stop cooperatively: Git Bash's kill expects an MSYS PID, not a Windows PID.
        Files.writeString(
                workflow,
                """
                name: daemon
                tasks:
                  - id: service
                    spec:
                      run: "while test ! -f stopped-marker; do :; done"
                      ready:
                        cmd: "test -f marker"
                        interval: 100ms
                      stop: 'test -f marker && touch stopped-marker'
                """);
        var settings =
                new ServerSettings("127.0.0.1", 0, directory.resolve("server.json"), directory);
        var context = ServerContext.open(settings);
        try (var running = ServerBootstrap.start(context)) {
            var client = HttpClient.newHttpClient();
            var base = "http://127.0.0.1:" + running.port();
            var submitted =
                    request(
                            client,
                            base + "/api/runs",
                            Json.toJson(
                                    new RunResource.Submit(
                                            directory.toString(), workflow.toString(), 1, null)));
            assertThat(submitted.statusCode()).isEqualTo(202);
            var id = Json.parse(submitted.body()).get("runId").asString();
            try {
                var deadline = System.nanoTime() + 15_000_000_000L;
                String state;
                do {
                    Thread.sleep(100);
                    state = request(client, base + "/api/runs/" + id, null).body();
                } while (state.contains("\"state\":\"RUNNING\"") && System.nanoTime() < deadline);
                assertThat(state).contains("\"state\":\"SUCCESS\"").contains("\"state\":\"READY\"");
                var daemons = context.store().daemons(id);
                assertThat(daemons).hasSize(1);
                var daemon = daemons.values().iterator().next().getFirst();
                assertThat(DaemonManager.mayBeRunning(daemon)).isTrue();
                assertThat(request(client, base + "/api/runs/" + id + "/daemons", null).body())
                        .contains("READY");
                var serverStop =
                        HttpRequest.newBuilder(URI.create(base + SystemResource.STOP_PATH))
                                .header("X-Devpulse-Client", "test")
                                .header(SystemResource.BOOT_HEADER, running.bootId())
                                .POST(HttpRequest.BodyPublishers.noBody())
                                .build();
                HttpResponse<String> refused;
                do {
                    refused = client.send(serverStop, HttpResponse.BodyHandlers.ofString());
                    if (refused.body().contains("RUN_ACTIVE")) {
                        Thread.sleep(25);
                    }
                } while (refused.body().contains("RUN_ACTIVE") && System.nanoTime() < deadline);
                assertThat(refused.statusCode()).isEqualTo(409);
                assertThat(refused.body()).contains("DAEMON_ACTIVE");
                var stopped =
                        request(
                                client,
                                base + "/api/runs/" + id + "/daemons/stop",
                                Json.toJson(new RunResource.StopDaemons("service", null)));
                assertThat(stopped.statusCode()).isEqualTo(200);
                assertThat(stopped.body()).contains("service").contains("\"failures\":[]");
                assertThat(directory.resolve("stopped-marker")).exists();
                assertThat(DaemonManager.mayBeRunning(daemon)).isFalse();
                assertThat(settings.runs().resolve(id).resolve("plan.conf")).exists();
                assertThat(directory.resolve(".devpulse")).doesNotExist();
                assertThat(
                                context.store()
                                        .daemons(id)
                                        .values()
                                        .iterator()
                                        .next()
                                        .getFirst()
                                        .stoppedAt())
                        .isNotNull();
                assertThat(Files.exists(directory.resolve(".devpulse").resolve("state.mv.db")))
                        .isFalse();
            } finally {
                var path = settings.runs().resolve(id);
                for (var entry : context.store().daemons(id).entrySet()) {
                    DaemonManager.stop(context.store(), path, entry.getKey());
                }
            }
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
