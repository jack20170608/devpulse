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
            var dashboard = read(client, base + "/");
            assertThat(dashboard)
                    .contains(
                            "aria-label=\"Run summary\"",
                            "src=\"/logo.svg\"",
                            "rel=\"icon\"",
                            "Run dependency graph",
                            "Run timeline",
                            "Task table",
                            "data-dag-view=\"graph\"",
                            "data-minimize=\"sidebar\"",
                            "data-minimize=\"run-panel\"",
                            "Close task details",
                            "aria-controls=\"task-details-panel\"",
                            "aria-controls=\"task-result-panel\"",
                            "aria-controls=\"task-log-panel\"",
                            "id=\"task-result\"",
                            "id=\"task-log\"",
                            "data-filter=\"active\"",
                            "Run history",
                            "id=\"global-search\"",
                            "id=\"search-summary\"",
                            "id=\"toggle-run-filters\"",
                            "dsh-icon-panel-left",
                            "dsh-icon-close",
                            "data-page=\"agent\" role=\"tabpanel\" aria-labelledby=\"session-chat\"",
                            "id=\"page-agent\" data-page=\"agent\"",
                            "id=\"agent-events\"",
                            "Select a workspace to chat with OpenCode.",
                            "data-page=\"workflows\" role=\"tabpanel\" aria-labelledby=\"session-workflows\"",
                            "aria-label=\"Workspace views\"",
                            "data-system=\"environment\"",
                            "data-system=\"configuration\"",
                            "<dialog id=\"system-dialog\"",
                            "data-workspace-action=\"rename\"",
                            "data-workspace-action=\"archive\"",
                            "Workflow files");
            assertThat(dashboard)
                    .doesNotContain(
                            "id=\"agent-sidebar\"",
                            "type=\"password\"",
                            "data-page=\"environment\"",
                            "search-workspaces",
                            "toggle-run-tools",
                            ":has(.task-inspector");
            assertThat(dashboard.substring(0, dashboard.indexOf("</aside>")))
                    .containsSubsequence(
                            "id=\"workspace-list\"", "id=\"runs\"", "id=\"system-menu\"");
            assertThat(dashboard)
                    .containsPattern("</section>\\s*<aside id=\"task-inspector\"[^>]* hidden>")
                    .doesNotContain("id=\"dag-drawer\"");
            assertThat(read(client, base + "/api/runs/" + id + "/logs/missing"))
                    .contains("TARGET_INVALID");

            var script = read(client, base + "/dashboard.js");
            assertThat(script)
                    .contains(
                            "\"X-Devpulse-Client\": \"dashboard\"",
                            "await postJson(agentPath(id) + \"/prompt\", {text})",
                            "Workflow source",
                            "Run workflow",
                            "Select a workspace to run this workflow.",
                            "function paintTaskResult(task)",
                            "function paintDagTask(task)",
                            "run-date-heading",
                            "run-status-dot");
            var css = read(client, base + "/dashboard.css");
            assertThat(css)
                    .contains(
                            ":root {",
                            ".task-inspector",
                            ".result-summary",
                            "run-workbench.has-inspector",
                            "not(.panel-heading):not(.dag-header)");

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
