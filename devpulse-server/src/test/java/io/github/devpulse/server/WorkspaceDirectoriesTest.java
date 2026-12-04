package io.github.devpulse.server;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.server.api.SystemResource;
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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WorkspaceDirectoriesTest {
    @Test
    void browsesImmediateDirectoriesAndOnlyShowsHiddenOnRequest(@TempDir Path home)
            throws Exception {
        var root = Files.createDirectory(home.resolve("projects"));
        var directory = Files.createDirectory(root.resolve("sample folder"));
        Files.createDirectory(directory.resolve("nested"));
        Files.createDirectory(root.resolve(".archived"));
        Files.createFile(root.resolve("notes.txt"));
        var settings = new ServerSettings("127.0.0.1", 0, home.resolve("server.json"), home);
        try (var running = ServerBootstrap.start(ServerContext.open(settings));
                var client = HttpClient.newHttpClient()) {
            var base = "http://127.0.0.1:" + running.port() + "/api/workspaces/directories";
            var location = base + "?path=" + encode(root.resolve(".").toString());
            assertThat(get(client, location, false).statusCode()).isEqualTo(401);

            var response = get(client, location, true);
            assertThat(response.statusCode()).isEqualTo(200);
            var list = Json.fromJson(response.body(), SystemResource.Directories.class);
            assertThat(list.path()).isEqualTo(root.toRealPath().toString());
            assertThat(list.parent()).isEqualTo(home.toRealPath().toString());
            assertThat(list.directories())
                    .containsExactly(
                            new SystemResource.DirectoryEntry(
                                    "sample folder", directory.toRealPath().toString()));

            var all = get(client, location + "&hidden=true", true);
            assertThat(all.statusCode()).isEqualTo(200);
            assertThat(Json.fromJson(all.body(), SystemResource.Directories.class).directories())
                    .extracting(SystemResource.DirectoryEntry::name)
                    .containsExactly(".archived", "sample folder");
            assertThat(get(client, base + "?path=relative", true).statusCode()).isEqualTo(400);
            var file = base + "?path=" + encode(root.resolve("notes.txt").toString());
            assertThat(get(client, file, true).statusCode()).isEqualTo(404);
        }
    }

    private static String encode(String path) {
        return URLEncoder.encode(path, StandardCharsets.UTF_8);
    }

    private static HttpResponse<String> get(HttpClient client, String url, boolean authenticated)
            throws Exception {
        var request = HttpRequest.newBuilder(URI.create(url));
        if (authenticated) {
            request.header("X-Devpulse-Client", "test");
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
