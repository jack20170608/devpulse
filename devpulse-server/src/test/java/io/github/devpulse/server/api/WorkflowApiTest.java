package io.github.devpulse.server.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.server.ServerBootstrap;
import io.github.devpulse.server.ServerContext;
import io.github.devpulse.server.config.ServerSettings;
import io.github.devpulse.server.json.Json;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WorkflowApiTest {
    private static final String CONTENT = "tasks:\n  - id: check\n    spec:\n      run: 'true'\n";
    @TempDir Path directory;

    @Test
    void fileIsTheSourceOfTruthAndWritesAreConditional() throws Exception {
        try (var running = start()) {
            var base = base(running);
            var path = base + "/build?source=project&workspace=" + encode(directory);
            var created = put(path, CONTENT, null, "*");
            assertThat(created.statusCode()).isEqualTo(200);
            var file = directory.resolve(".workflow/build.yaml");
            assertThat(Files.readString(file)).isEqualTo(CONTENT);
            var permissions = Files.getFileAttributeView(file, PosixFileAttributeView.class);
            var originalPermissions =
                    permissions == null ? null : permissions.readAttributes().permissions();
            var tag = created.headers().firstValue("ETag").orElseThrow();
            assertThat(put(path, CONTENT, null, "*").statusCode()).isEqualTo(412);
            assertThat(put(path, CONTENT, null, null).statusCode()).isEqualTo(428);

            var edited = CONTENT + "# external edit\n";
            Files.writeString(file, edited);
            var read = get(path);
            assertThat(Json.parse(read.body()).get("workflow").get("content").asText())
                    .isEqualTo(edited);
            assertThat(put(path, CONTENT, tag, null).statusCode()).isEqualTo(412);
            var updated = put(path, CONTENT, read.headers().firstValue("ETag").orElseThrow(), null);
            assertThat(updated.statusCode()).isEqualTo(200);
            assertThat(Files.readString(file)).isEqualTo(CONTENT);
            if (permissions != null) {
                assertThat(Files.getPosixFilePermissions(file)).isEqualTo(originalPermissions);
            }
            var list = get(base + "?source=project&workspace=" + encode(directory.resolve(".")));
            var contents = Json.parse(list.body());
            assertThat(contents.get("workspace").asText())
                    .isEqualTo(directory.toRealPath().toString());
            assertThat(contents.get("workflows").size()).isEqualTo(1);
        }
    }

    @Test
    void rejectsInvalidInputAndDoesNotCreateAFile() throws Exception {
        try (var running = start()) {
            var base = base(running);
            var invalid = base + "/build?source=project&workspace=" + encode(directory);
            assertThat(put(invalid, "tasks: []", null, "*").statusCode()).isEqualTo(422);
            assertThat(Files.exists(directory.resolve(".workflow/build.yaml"))).isFalse();
            assertThat(get(base + "?source=project&workspace=.").statusCode()).isEqualTo(400);
            assertThat(get(invalid + "&revision=1").statusCode()).isEqualTo(400);
            assertThat(
                            get(base
                                            + "?source=project&workspace="
                                            + encode(directory.resolve("missing")))
                                    .statusCode())
                    .isEqualTo(404);
            assertThat(
                            put(
                                            base
                                                    + "/build?source=auto&workspace="
                                                    + encode(directory),
                                            CONTENT,
                                            null,
                                            "*")
                                    .statusCode())
                    .isEqualTo(400);
        }
    }

    @Test
    void requiresAuthentication() throws Exception {
        try (var running = start()) {
            var response =
                    HttpClient.newHttpClient()
                            .send(
                                    HttpRequest.newBuilder(
                                                    URI.create(base(running) + "?source=user"))
                                            .build(),
                                    HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).isEqualTo(401);
        }
    }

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

    static String base(ServerBootstrap.Running running) {
        return "http://127.0.0.1:" + running.port() + "/api/workflows";
    }

    static String encode(Path path) {
        return URLEncoder.encode(path.toString(), StandardCharsets.UTF_8);
    }

    static HttpResponse<String> get(String url) throws Exception {
        return HttpClient.newHttpClient()
                .send(
                        HttpRequest.newBuilder(URI.create(url))
                                .header("X-Devpulse-Client", "test")
                                .build(),
                        HttpResponse.BodyHandlers.ofString());
    }

    static HttpResponse<String> put(String url, String content, String match, String none)
            throws Exception {
        var request =
                HttpRequest.newBuilder(URI.create(url))
                        .header("X-Devpulse-Client", "test")
                        .header("Content-Type", "application/json");
        if (match != null) request.header("If-Match", match);
        if (none != null) request.header("If-None-Match", none);
        return HttpClient.newHttpClient()
                .send(
                        request.PUT(
                                        HttpRequest.BodyPublishers.ofString(
                                                Json.toJson(new WorkflowDto.PutRequest(content))))
                                .build(),
                        HttpResponse.BodyHandlers.ofString());
    }
}
