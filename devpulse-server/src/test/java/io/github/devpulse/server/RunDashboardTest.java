package io.github.devpulse.server;

import static org.assertj.core.api.Assertions.assertThat;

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

class RunDashboardTest {
    @Test
    void showsTheActualRunAndItsLog(@TempDir Path directory) throws Exception {
        var workflow = directory.resolve("build.yaml");
        Files.writeString(
                workflow,
                """
                name: Build
                tasks:
                  - id: build
                    outputs: [build_id]
                    shell: |
                        echo dashboard-test
                        echo "build_id=7" >> "$DEVPULSE_OUTPUT"
                        sleep 3
                """);
        var settings = AppConfig.embedded(directory.resolve("server.json"), directory);
        try (var running = ServerBootstrap.start(ServerContext.open(settings))) {
            var client = HttpClient.newHttpClient();
            var base = "http://127.0.0.1:" + running.port();
            var payload =
                    Json.toJson(
                            new io.github.devpulse.server.api.RunResource.Submit(
                                    directory.toString(), workflow.toString(), 1, null));
            var request =
                    HttpRequest.newBuilder(URI.create(base + "/api/runs"))
                            .header("X-Devpulse-Client", "test")
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString(payload))
                            .build();
            var submitted = client.send(request, HttpResponse.BodyHandlers.ofString());
            assertThat(submitted.statusCode()).isEqualTo(202);
            var id = Json.parse(submitted.body()).get("runId").asString();
            var duplicate = client.send(request, HttpResponse.BodyHandlers.ofString());
            assertThat(duplicate.statusCode()).isEqualTo(409);
            assertThat(duplicate.body()).contains("RUN_ACTIVE");
            var current = read(client, base + "/api/runs/" + id);
            assertThat(current).contains("\"state\":\"RUNNING\"").contains("\"name\":\"build\"");
            assertThat(read(client, base + "/api/runs")).contains(id);
            var deadline = System.nanoTime() + 15_000_000_000L;
            while (!current.contains("\"state\":\"SUCCESS\"") && System.nanoTime() < deadline) {
                Thread.sleep(100);
                current = read(client, base + "/api/runs/" + id);
            }
            assertThat(current)
                    .contains("\"state\":\"SUCCESS\"")
                    .contains("\"outputs\":{\"build_id\":\"7\"}")
                    .contains("\"attempts\":1");
            assertThat(read(client, base + "/api/runs/" + id + "/logs/build"))
                    .contains("dashboard-test");
            assertThat(read(client, base + "/api/runs/" + id + "/logs/missing"))
                    .contains("TARGET_INVALID");

            var dashboard = read(client, base + "/");
            assertThat(dashboard)
                    .contains(
                            "lang=\"zh-CN\"",
                            "href=\"/workbench.css\"",
                            "src=\"/workbench.js\"",
                            "aria-label=\"工作区导航\"",
                            "id=\"workspace-list\"",
                            "id=\"chat-list\"",
                            "id=\"workflow-list\"",
                            "id=\"run-title\"",
                            "id=\"run-workflow\"",
                            "id=\"view-definition\"",
                            "id=\"run-tabs\"",
                            "data-run-view=\"graph\"",
                            "data-run-view=\"timeline\"",
                            "data-run-view=\"tasks\"",
                            "id=\"dag-board\"",
                            "id=\"chat-form\"",
                            "id=\"chat-input\"",
                            "id=\"task-title\"",
                            "data-task-tab=\"result\"",
                            "id=\"result-list\"",
                            "id=\"result-preview\"",
                            "id=\"workspace-dialog\"",
                            "id=\"definition-dialog\"",
                            "id=\"nav-toggle\"",
                            "id=\"detail-toggle\"",
                            "id=\"detail-expand\"",
                            "id=\"detail-resizer\"",
                            "id=\"wb-backdrop\"",
                            "运行工作流",
                            "任务详情");
            assertThat(dashboard)
                    .doesNotContain(
                            "id=\"agent-sidebar\"",
                            "type=\"password\"",
                            "data-page=\"environment\"",
                            "search-workspaces",
                            "id=\"system-dialog\"");

            var script = read(client, base + "/workbench.js");
            assertThat(script)
                    .contains(
                            "\"X-Devpulse-Client\": \"workbench\"",
                            "/api/opencode/sessions",
                            "resultEntriesFor",
                            "renderWorkflowList",
                            "renderGraph",
                            "submitWorkflow",
                            "renderTaskTable");
            var css = read(client, base + "/workbench.css");
            assertThat(css)
                    .contains(
                            ":root {",
                            ".chat-dock",
                            ".wb-task-table",
                            ".preview-shell",
                            ".result-item");

            var logo =
                    client.send(
                            HttpRequest.newBuilder(URI.create(base + "/logo.svg"))
                                    .header("X-Devpulse-Client", "test")
                                    .GET()
                                    .build(),
                            HttpResponse.BodyHandlers.ofString());
            assertThat(logo.statusCode()).isEqualTo(200);
            assertThat(logo.headers().firstValue("Content-Type").orElseThrow())
                    .contains("image/svg+xml");
            assertThat(logo.body()).contains("<svg").contains("devpulse");
        }
    }

    private static String read(HttpClient client, String url) throws Exception {
        var request =
                HttpRequest.newBuilder(URI.create(url))
                        .header("X-Devpulse-Client", "test")
                        .GET()
                        .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString()).body();
    }
}
