package io.github.devpulse.server;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.execution.RetryPlan;
import io.github.devpulse.server.api.RunResource;
import io.github.devpulse.server.config.AppConfig;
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

class RunRetryApiTest {
    @Test
    void retriesFailedTaskWithReusedOutputsAndRecordsTheParent(@TempDir Path workspace)
            throws Exception {
        var file = workspace.resolve("release.yaml");
        Files.writeString(
                file,
                """
                tasks:
                  - id: prepare
                    register: prep
                    outputs: [version]
                    failed_when: result.rc != 7
                    shell: |
                        echo invoked >> invocations
                        echo 'version=1.2.3' >> "$DEVPULSE_OUTPUT"
                        printf ready
                        exit 7
                  - id: publish
                    needs: [prepare]
                    when: prep.rc == 7 and prep.stdout == 'ready'
                    environment:
                      VERSION: "{{ prep.outputs.version }}"
                    shell: 'test -f allow && printf "%s" "$VERSION" > published'
                """);
        var settings = AppConfig.embedded(workspace.resolve("server.json"), workspace);
        var context = ServerContext.open(settings);
        try (var running = ServerBootstrap.start(context);
                var client = HttpClient.newHttpClient()) {
            var base = "http://127.0.0.1:" + running.port() + "/api/runs";
            var initial =
                    request(
                            client,
                            base,
                            Json.toJson(
                                    new RunResource.Submit(
                                            workspace.toString(), file.toString(), 1, null)));
            assertThat(initial.statusCode()).isEqualTo(202);
            var parent = Json.fromJson(initial.body(), RunResource.Submitted.class).runId();
            assertThat(await(client, base + "/" + parent).result().state().name())
                    .isEqualTo("FAILED");

            var retryPath = base + "/" + parent + "/retry";
            var preview = request(client, retryPath, "{\"dryRun\":true}");
            assertThat(preview.statusCode()).isEqualTo(200);
            var plan = Json.fromJson(preview.body(), RetryPlan.class);
            assertThat(plan.reuse()).containsExactly("prepare");
            assertThat(plan.rerun()).containsExactly("publish");
            assertThat(context.store().runs(null, 10)).hasSize(1);
            var full = request(client, retryPath, "{\"dryRun\":true,\"fromScratch\":true}");
            assertThat(full.statusCode()).isEqualTo(200);
            assertThat(Json.fromJson(full.body(), RetryPlan.class).rerun())
                    .containsExactly("prepare", "publish");

            Files.createFile(workspace.resolve("allow"));
            var started = request(client, retryPath, "{}");
            assertThat(started.statusCode()).isEqualTo(202);
            var child = Json.fromJson(started.body(), RunResource.Submitted.class).runId();
            assertThat(child).isNotEqualTo(parent);
            assertThat(await(client, base + "/" + child).result().state().name())
                    .isEqualTo("SUCCESS");
            assertThat(Files.readString(workspace.resolve("published"))).isEqualTo("1.2.3");
            assertThat(Files.readAllLines(workspace.resolve("invocations")))
                    .containsExactly("invoked");
            assertThat(context.store().run(child).orElseThrow().parentRunId()).isEqualTo(parent);
            assertThat(context.store().tasks(child).getFirst().reusedFrom()).isEqualTo(parent);
            assertThat(context.store().tasks(child).getFirst().exitCode()).isEqualTo(7);
            var task =
                    Json.parse(request(client, base + "/" + child, null).body())
                            .get("snapshot")
                            .get("tasks")
                            .get(0);
            assertThat(task.get("action").asText()).isEqualTo("shell");
            assertThat(task.get("outcome").asText()).isEqualTo("SUCCESS");
            assertThat(task.get("failed").asBoolean()).isFalse();
            assertThat(task.get("skipped").asBoolean()).isFalse();
            assertThat(task.get("result").get("stdout").asText()).isEqualTo("ready");
        }
    }

    private static RunResource.Completion await(HttpClient client, String url) throws Exception {
        var deadline = System.nanoTime() + Duration.ofSeconds(15).toNanos();
        do {
            var response = request(client, url + "/completion", null);
            if (response.statusCode() == 200) {
                return Json.fromJson(response.body(), RunResource.Completion.class);
            }
            assertThat(response.statusCode()).isEqualTo(202);
            Thread.sleep(25);
        } while (System.nanoTime() < deadline);
        throw new AssertionError("Run did not finish: " + url);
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
