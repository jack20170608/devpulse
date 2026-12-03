package io.github.devpulse.server;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.bash.DaemonManager;
import io.github.devpulse.server.api.RunResource;
import io.github.devpulse.server.config.ServerSettings;
import io.github.devpulse.server.json.Json;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DaemonChildProcessTest {
    @Test
    void stoppingADaemonTerminatesItsChild(@TempDir Path directory) throws Exception {
        var workflow = directory.resolve("daemon.yaml");
        Files.writeString(
                workflow,
                """
                name: daemon
                tasks:
                  - id: service
                    spec:
                      run: >-
                        sleep 60 & child=$!;
                        if ps -W >/dev/null 2>&1; then
                          ps -W | awk -v child="$child" '$1 == child { print $4 }' > child.pid;
                        else echo "$child" > child.pid; fi;
                        wait "$child"
                      ready:
                        cmd: "true"
                        interval: 100ms
                """);
        var context =
                ServerContext.open(
                        new ServerSettings(
                                "127.0.0.1", 0, directory.resolve("server.json"), directory));
        ProcessHandle child = null;
        Instant childStarted = null;
        try (var running = ServerBootstrap.start(context)) {
            var client = HttpClient.newHttpClient();
            var base = "http://127.0.0.1:" + running.port() + "/api/runs";
            var response =
                    request(
                            client,
                            base,
                            Json.toJson(
                                    new RunResource.Submit(
                                            directory.toString(), workflow.toString(), 1, null)));
            assertThat(response.statusCode()).isEqualTo(202);
            var id = Json.fromJson(response.body(), RunResource.Submitted.class).runId();
            try {
                var deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
                var pidFile = directory.resolve("child.pid");
                while ((!Files.exists(pidFile) || Files.size(pidFile) == 0)
                        && System.nanoTime() < deadline) {
                    Thread.sleep(50);
                }
                assertThat(Files.exists(pidFile)).isTrue();
                var pid = Long.parseLong(Files.readString(pidFile).trim());
                child = ProcessHandle.of(pid).orElseThrow();
                assertThat(child.info().command().orElseThrow()).containsIgnoringCase("sleep");
                childStarted = child.info().startInstant().orElseThrow();
                assertThat(child.isAlive()).isTrue();
                while (context.store().daemons(id).isEmpty() && System.nanoTime() < deadline) {
                    Thread.sleep(50);
                }
                var stopped =
                        request(
                                client,
                                base + "/" + id + "/daemons/stop",
                                Json.toJson(new RunResource.StopDaemons("service", null)));
                assertThat(stopped.statusCode()).isEqualTo(200);
                assertThat(Json.fromJson(stopped.body(), RunResource.StopResult.class).failures())
                        .isEmpty();
                assertThat(child.isAlive()).isFalse();
            } finally {
                if (child != null
                        && child.isAlive()
                        && child.info().startInstant().filter(childStarted::equals).isPresent()) {
                    child.destroyForcibly();
                    child.onExit().get(5, TimeUnit.SECONDS);
                }
                var runDirectory = directory.resolve(".devpulse").resolve("runs").resolve(id);
                for (var entry : context.store().daemons(id).entrySet()) {
                    DaemonManager.stop(context.store(), runDirectory, entry.getKey());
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
