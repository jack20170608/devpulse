package io.github.devpulse.server;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.server.api.SystemResource;
import io.github.devpulse.server.json.Json;
import io.github.devpulse.server.state.ServerState;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Guards the daemon entry point's argument handling without starting a server. */
class ServerMainTest {
    @Test
    void helpExitsSuccessfully() {
        assertThat(ServerMain.run(new String[] {"--help"})).isZero();
    }

    @Test
    void unknownArgumentIsAUsageError() {
        assertThat(ServerMain.run(new String[] {"--unknown"})).isEqualTo(2);
    }

    @Test
    void aMissingOptionValueIsAUsageError() {
        assertThat(ServerMain.run(new String[] {"--config"})).isEqualTo(2);
    }

    @Test
    void localEntryPointForwardsArgumentsAndExitCode() throws Exception {
        var java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        var process =
                new ProcessBuilder(
                                java,
                                "-cp",
                                System.getProperty("java.class.path"),
                                ServerMainLocal.class.getName(),
                                "-c")
                        .redirectErrorStream(true)
                        .start();
        try {
            assertThat(process.waitFor(30, TimeUnit.SECONDS))
                    .as("local entry point exits")
                    .isTrue();
            String output;
            try (var stream = process.getInputStream()) {
                output = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            }
            assertThat(process.exitValue()).isEqualTo(2);
            assertThat(output).contains("--config needs a value");
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
                process.waitFor();
            }
        }
    }

    @Test
    void localEntryPointStartsServer(@TempDir Path home) throws Exception {
        int port;
        try (var socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        var config = home.resolve("server.conf");
        Files.writeString(
                config,
                """
                devpulse {
                  server { host = 127.0.0.1, port = %d, browser-auth = false }
                  run { directory = "%s" }
                  storage {
                    database = "%s"
                    runs = "%s"
                  }
                }
                """
                        .formatted(port, home, home.resolve("server-data"), home.resolve("runs")));
        var java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        var process =
                new ProcessBuilder(
                                java,
                                "-Duser.home=" + home,
                                "-cp",
                                System.getProperty("java.class.path"),
                                ServerMainLocal.class.getName(),
                                "-c",
                                config.toString())
                        .redirectErrorStream(true)
                        .redirectOutput(home.resolve("server.log").toFile())
                        .start();
        try {
            var client = HttpClient.newHttpClient();
            var request =
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/health"))
                            .timeout(Duration.ofSeconds(1))
                            .GET()
                            .build();
            HttpResponse<String> response = null;
            var deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(45);
            while (process.isAlive() && System.nanoTime() < deadline) {
                try {
                    response = client.send(request, HttpResponse.BodyHandlers.ofString());
                    break;
                } catch (java.io.IOException exception) {
                    Thread.sleep(100);
                }
            }
            assertThat(response)
                    .as(
                            "server responds to health check; log: %s",
                            Files.readString(home.resolve("server.log")))
                    .isNotNull();
            assertThat(response.statusCode()).isEqualTo(200);
            var boot = Json.fromJson(response.body(), SystemResource.Health.class).bootId();
            var stop =
                    HttpRequest.newBuilder(
                                    URI.create(
                                            "http://127.0.0.1:" + port + SystemResource.STOP_PATH))
                            .timeout(Duration.ofSeconds(5))
                            .header("X-Devpulse-Client", "test")
                            .header(SystemResource.BOOT_HEADER, boot)
                            .POST(HttpRequest.BodyPublishers.noBody())
                            .build();
            assertThat(client.send(stop, HttpResponse.BodyHandlers.ofString()).statusCode())
                    .isEqualTo(202);
            assertThat(process.waitFor(10, TimeUnit.SECONDS)).isTrue();
            assertThat(process.exitValue()).isZero();
            assertThat(ServerState.read(home.resolve(".devpulse/server.json"))).isEmpty();
        } finally {
            process.destroy();
            if (!process.waitFor(5, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                process.waitFor();
            }
        }
    }

    @Test
    void explicitMissingConfigIsAUsageError(@org.junit.jupiter.api.io.TempDir Path directory) {
        assertThat(
                        ServerMain.run(
                                new String[] {"-c", directory.resolve("missing.conf").toString()}))
                .isEqualTo(2);
    }
}
