package io.github.devpulse.server.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.server.ServerBootstrap;
import io.github.devpulse.server.ServerContext;
import io.github.devpulse.server.config.ServerSettings;
import io.github.devpulse.server.http.Auth;
import io.github.devpulse.server.json.Json;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;

/**
 * Guards the workflow registry API: push creates a revision, updates are guarded by HTTP
 * preconditions, and the list/detail reads expose what was written.
 */
class WorkflowApiTest {
    private static final String CONTENT = "tasks:\n  - id: check\n    spec:\n      run: 'true'\n";

    @TempDir Path directory;

    private ServerBootstrap.Running start() throws Exception {
        return ServerBootstrap.start(
                ServerContext.open(
                        new ServerSettings(
                                "127.0.0.1",
                                0,
                                directory.resolve("server.json"),
                                directory,
                                directory.resolve("server.mv.db"))));
    }

    private HttpResponse<String> get(ServerBootstrap.Running running, String path)
            throws Exception {
        var request =
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + running.port() + path))
                        .header(Auth.CLIENT_HEADER, "test")
                        .GET()
                        .build();
        return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> put(ServerBootstrap.Running running, String path, String body)
            throws Exception {
        return put(running, path, body, null);
    }

    private HttpResponse<String> put(
            ServerBootstrap.Running running, String path, String body, String ifMatch)
            throws Exception {
        return put(running, path, body, ifMatch, null);
    }

    private HttpResponse<String> put(
            ServerBootstrap.Running running,
            String path,
            String body,
            String ifMatch,
            String ifNoneMatch)
            throws Exception {
        var builder =
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + running.port() + path))
                        .header(Auth.CLIENT_HEADER, "test")
                        .header("Content-Type", "application/json");
        if (ifMatch != null) {
            builder.header("If-Match", ifMatch);
        }
        if (ifNoneMatch != null) {
            builder.header("If-None-Match", ifNoneMatch);
        }
        return HttpClient.newHttpClient()
                .send(
                        builder.PUT(HttpRequest.BodyPublishers.ofString(body)).build(),
                        HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> create(ServerBootstrap.Running running, String path, String body)
            throws Exception {
        return put(running, path, body, null, "*");
    }

    private String push(String content) {
        return Json.toJson(new WorkflowDto.PushRequest(directory.toString(), content, "Build"));
    }

    private static JsonNode tree(HttpResponse<String> response) {
        return Json.parse(response.body());
    }

    @Test
    void pushesAWorkflowAndReadsItBack() throws Exception {
        try (var running = start()) {
            var pushed = create(running, "/api/workflows/build", push(CONTENT));

            assertThat(pushed.statusCode()).isEqualTo(200);
            var head = tree(pushed).get("workflow");
            assertThat(head.get("revision").asInt()).isEqualTo(1);
            assertThat(head.get("hash").asText()).hasSize(64);
            assertThat(head.get("content").asText()).isEqualTo(CONTENT);
            assertThat(head.get("updatedAt").isTextual()).isTrue();
            assertThat(Instant.parse(head.get("updatedAt").asText())).isNotNull();

            var listed = get(running, "/api/workflows?workspace=" + encode(directory));
            assertThat(listed.statusCode()).isEqualTo(200);
            assertThat(tree(listed).get("workflows").size()).isEqualTo(1);

            var detail = get(running, "/api/workflows/build?workspace=" + encode(directory));
            assertThat(detail.statusCode()).isEqualTo(200);
            assertThat(tree(detail).get("workflow").get("content").asText()).isEqualTo(CONTENT);
        }
    }

    @Test
    void requiresNativeHttpPreconditionsForAPush() throws Exception {
        try (var running = start()) {
            create(running, "/api/workflows/build", push(CONTENT));

            var noPrecondition = put(running, "/api/workflows/build", push(CONTENT + "# edited\n"));
            assertThat(noPrecondition.statusCode()).isEqualTo(428);
            assertThat(tree(noPrecondition).get("error").get("code").asText())
                    .isEqualTo("PRECONDITION_REQUIRED");

            var duplicateCreate =
                    create(running, "/api/workflows/build", push(CONTENT + "# again\n"));
            assertThat(duplicateCreate.statusCode()).isEqualTo(412);
            assertThat(tree(duplicateCreate).get("error").get("code").asText())
                    .isEqualTo("PRECONDITION_FAILED");
        }
    }

    @Test
    void advancesTheRevisionAndListsHistoryNewestFirst() throws Exception {
        try (var running = start()) {
            create(running, "/api/workflows/build", push(CONTENT));
            var etag =
                    get(running, "/api/workflows/build?workspace=" + encode(directory))
                            .headers()
                            .firstValue("ETag")
                            .orElseThrow();
            put(running, "/api/workflows/build", push(CONTENT + "# edited\n"), etag);

            var revisions =
                    get(running, "/api/workflows/build/revisions?workspace=" + encode(directory));

            assertThat(revisions.statusCode()).isEqualTo(200);
            var list = tree(revisions).get("revisions");
            assertThat(list.size()).isEqualTo(2);
            assertThat(list.get(0).get("revision").asInt()).isEqualTo(2);
            assertThat(list.get(1).get("revision").asInt()).isEqualTo(1);
        }
    }

    @Test
    void readsAnImmutableRevisionByNumber() throws Exception {
        try (var running = start()) {
            create(running, "/api/workflows/build", push(CONTENT));

            var revision =
                    get(running, "/api/workflows/build/revisions/1?workspace=" + encode(directory));

            assertThat(revision.statusCode()).isEqualTo(200);
            var workflow = tree(revision).get("workflow");
            assertThat(workflow.get("revision").asInt()).isEqualTo(1);
            assertThat(workflow.get("content").asText()).isEqualTo(CONTENT);
            assertThat(workflow.get("createdAt").isTextual()).isTrue();
            assertThat(Instant.parse(workflow.get("createdAt").asText())).isNotNull();
            // A revision has no display name; the mapper omits the null rather than sending it.
            assertThat(workflow.has("name")).isFalse();

            // The query form stays as an alias during the transition.
            var alias =
                    get(
                            running,
                            "/api/workflows/build?workspace=" + encode(directory) + "&revision=1");
            assertThat(alias.statusCode()).isEqualTo(200);
        }
    }

    @Test
    void usesEtagForOptimisticUpdates() throws Exception {
        try (var running = start()) {
            create(running, "/api/workflows/build", push(CONTENT));
            var head = get(running, "/api/workflows/build?workspace=" + encode(directory));
            var etag = head.headers().firstValue("ETag").orElseThrow();

            assertThat(etag).matches("\"[0-9a-f]{64}\"");
            var updated = put(running, "/api/workflows/build", push(CONTENT + "# edited\n"), etag);
            assertThat(updated.statusCode()).isEqualTo(200);
            assertThat(updated.headers().firstValue("ETag").orElseThrow()).isNotEqualTo(etag);

            var stale = put(running, "/api/workflows/build", push(CONTENT + "# stale\n"), etag);
            assertThat(stale.statusCode()).isEqualTo(412);
            assertThat(tree(stale).get("error").get("code").asText())
                    .isEqualTo("PRECONDITION_FAILED");
            assertThat(stale.headers().firstValue("ETag")).isPresent();
        }
    }

    @Test
    void reportsAnUnknownWorkspaceAsTargetInvalid() throws Exception {
        try (var running = start()) {
            var response =
                    get(
                            running,
                            "/api/workflows?workspace=" + encode(directory.resolve("missing")));

            assertThat(response.statusCode()).isEqualTo(404);
            assertThat(response.body()).contains("TARGET_INVALID");
        }
    }

    @Test
    void refusesAWorkflowRequestWithoutCredentials() throws Exception {
        try (var running = start()) {
            var request =
                    HttpRequest.newBuilder(
                                    URI.create(
                                            "http://127.0.0.1:"
                                                    + running.port()
                                                    + "/api/workflows?workspace="
                                                    + encode(directory)))
                            .GET()
                            .build();
            var response =
                    HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());

            assertThat(response.statusCode()).isEqualTo(401);
            assertThat(response.body()).contains("AUTH_REQUIRED");
        }
    }

    private static String encode(Path path) {
        return URLEncoder.encode(path.toString(), StandardCharsets.UTF_8);
    }
}
