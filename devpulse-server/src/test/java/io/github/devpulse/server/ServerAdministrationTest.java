package io.github.devpulse.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.devpulse.server.api.RunResource;
import io.github.devpulse.server.api.SystemResource;
import io.github.devpulse.server.config.AppConfig;
import io.github.devpulse.server.config.RunConfig;
import io.github.devpulse.server.config.StorageConfig;
import io.github.devpulse.server.config.WebConfig;
import io.github.devpulse.server.http.ApiException;
import io.github.devpulse.server.json.Json;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ServerAdministrationTest {
    @TempDir Path directory;

    @Test
    void showsTheActualStartupPolicyAndRejectsClientOverrides() throws Exception {
        var file = directory.resolve("config.conf");
        Files.writeString(file, "devpulse.run.max-jobs = 2\n");
        var config = AppConfig.load(file, null, null);
        var settings =
                new AppConfig(
                        new WebConfig(config.host(), 0),
                        new RunConfig(directory, config.bash(), config.maxJobs()),
                        config.log(),
                        new StorageConfig(directory.resolve("data"), directory.resolve("runs")),
                        config.opencode(),
                        directory.resolve("server.json"),
                        config.file(),
                        config.sources());
        try (var running = ServerBootstrap.start(ServerContext.open(settings))) {
            Files.writeString(file, "devpulse.run.max-jobs = 9\n");
            var actual = request(running, "/api/server/config", null, running.bootId());
            assertThat(actual.statusCode()).isEqualTo(200);
            var reported = Json.fromJson(actual.body(), SystemResource.Configuration.class);
            assertThat(reported.sources()).containsEntry("run.max-jobs", file.toString());
            assertThat(reported.values())
                    .containsEntry("run.max-jobs", "2")
                    .containsEntry("server.port", Integer.toString(running.port()));
            for (var path : new String[] {"/api/runs", "/api/runs/submissions"}) {
                var invalidBash =
                        request(running, path, submit(null, "/caller/bash"), running.bootId());
                assertThat(invalidBash.statusCode()).isEqualTo(400);
                assertThat(invalidBash.body()).contains("configured by the server");
                var invalidJobs = request(running, path, submit(3, null), running.bootId());
                assertThat(invalidJobs.statusCode()).isEqualTo(400);
                assertThat(invalidJobs.body()).contains("between 1 and 2");
            }
        }
    }

    @Test
    void refusesToStopActiveRunsAndClosesAdmissionWhenIdle() throws Exception {
        Files.writeString(
                directory.resolve("run.yaml"),
                "name: Build\ntasks:\n  - id: build\n    spec:\n      run: 'while :; do :; done'\n");
        var context =
                ServerContext.open(AppConfig.embedded(directory.resolve("state.json"), directory));
        try (var running = ServerBootstrap.start(context)) {
            var boot = running.bootId();
            var submitted = request(running, "/api/runs", submit(1, null), boot);
            assertThat(submitted.statusCode()).isEqualTo(202);
            var id = Json.fromJson(submitted.body(), RunResource.Submitted.class).runId();
            var refusal = request(running, SystemResource.STOP_PATH, "", boot);
            assertThat(refusal.statusCode()).isEqualTo(409);
            assertThat(refusal.body()).contains("RUN_ACTIVE");
            context.runs().cancel(id);
            var reservation = request(running, "/api/runs/submissions", submit(1, null), boot);
            assertThat(reservation.statusCode()).isEqualTo(201);
            var pending =
                    Json.fromJson(reservation.body(), RunResource.Reserved.class).submissionId();
            assertThat(request(running, SystemResource.STOP_PATH, "", "wrong").statusCode())
                    .isEqualTo(409);
            var deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
            HttpResponse<String> accepted;
            do {
                accepted = request(running, SystemResource.STOP_PATH, "", boot);
                if (accepted.statusCode() != 202) {
                    Thread.sleep(50);
                }
            } while (accepted.statusCode() != 202 && System.nanoTime() < deadline);
            assertThat(accepted.statusCode()).isEqualTo(202);
            var newRun = request(running, "/api/runs", submit(1, null), boot);
            assertThat(newRun.statusCode()).isEqualTo(503);
            assertThatThrownBy(() -> context.runs().start(pending))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("shutting down");
        }
    }

    @Test
    void reportsAnUnusableBashAndUnwritableStorageIndependently() throws Exception {
        var file = directory.resolve("config.conf");
        var missingBash = directory.resolve("missing-bash");
        Files.writeString(file, "devpulse.run.bash = " + Json.toJson(missingBash.toString()));
        var config = AppConfig.load(file, null, null);
        var blockedRuns = Files.createFile(directory.resolve("runs"));
        var settings =
                new AppConfig(
                        new WebConfig(config.host(), 0),
                        new RunConfig(directory, config.bash(), config.maxJobs()),
                        config.log(),
                        new StorageConfig(directory.resolve("data"), blockedRuns),
                        config.opencode(),
                        directory.resolve("server.json"),
                        config.file(),
                        config.sources());
        var report = SystemResource.inspect(settings);
        assertThat(report.error()).contains(missingBash.toString());
        assertThat(report.checks())
                .anySatisfy(check -> {
                    assertThat(check.name()).isEqualTo("storage.runs");
                    assertThat(check.ok()).isFalse();
                });
    }

    private String submit(Integer jobs, String bash) {
        return Json.toJson(
                new RunResource.Submit(
                        directory.toString(),
                        directory.resolve("run.yaml").toString(),
                        jobs,
                        bash));
    }

    private static HttpResponse<String> request(
            ServerBootstrap.Running running, String path, String body, String bootId)
            throws Exception {
        var request =
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + running.port() + path))
                        .header("X-Devpulse-Client", "test")
                        .header(SystemResource.BOOT_HEADER, bootId);
        if (body != null) {
            request.header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body));
        }
        return HttpClient.newHttpClient()
                .send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
