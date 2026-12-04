package io.github.devpulse.server;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.server.config.ServerSettings;
import io.github.devpulse.server.http.Auth;
import io.github.devpulse.server.state.ServerState;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Guards the loopback contract: a request carrying the client header is answered, one without it is
 * not.
 */
class ServerBootstrapTest {
    @TempDir Path directory;

    private static ServerBootstrap.Running start(ServerSettings settings) throws Exception {
        return ServerBootstrap.start(ServerContext.open(settings));
    }

    private static HttpResponse<String> get(ServerBootstrap.Running running, String path)
            throws Exception {
        return get(running, path, "test");
    }

    private static HttpResponse<String> get(
            ServerBootstrap.Running running, String path, String clientHeader) throws Exception {
        var builder =
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + running.port() + path))
                        .GET();
        if (clientHeader != null) {
            builder.header(Auth.CLIENT_HEADER, clientHeader);
        }
        return HttpClient.newHttpClient()
                .send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static HttpResponse<String> getWithCookie(
            ServerBootstrap.Running running, String path, String cookie) throws Exception {
        var request =
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + running.port() + path))
                        .header("Cookie", cookie)
                        .GET()
                        .build();
        return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
    }

    private static HttpResponse<String> getByToken(ServerBootstrap.Running running, String path)
            throws Exception {
        var request =
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + running.port() + path))
                        .GET()
                        .build();
        return HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .build()
                .send(request, HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void servesHealthWhenTheClientHeaderIsPresent() throws Exception {
        var settings =
                new ServerSettings("127.0.0.1", 0, directory.resolve("server.json"), directory);

        try (var running = start(settings)) {
            var response = get(running, "/api/health");

            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(response.body()).contains("\"view\":\"health\"");
            assertThat(response.body()).contains(running.bootId());
        }
    }

    @Test
    void refusesRequestsWithoutTheClientHeader() throws Exception {
        var settings =
                new ServerSettings("127.0.0.1", 0, directory.resolve("server.json"), directory);

        try (var running = start(settings)) {
            var response = get(running, "/api/health", null);

            assertThat(response.statusCode()).isEqualTo(401);
            assertThat(response.body()).contains("AUTH_REQUIRED");
        }
    }

    @Test
    void authenticatesWithTheBootTokenAndSetsACookie() throws Exception {
        var settings =
                new ServerSettings("127.0.0.1", 0, directory.resolve("server.json"), directory);

        try (var running = start(settings)) {
            var login = getByToken(running, "/?token=" + running.token());

            assertThat(login.statusCode()).isEqualTo(302);
            var setCookie = login.headers().firstValue("Set-Cookie").orElseThrow();
            assertThat(setCookie)
                    .contains("devpulse_session=")
                    .containsIgnoringCase("HttpOnly")
                    .contains("SameSite=Strict");
            var cookie = setCookie.split(";", 2)[0];

            var page = getWithCookie(running, "/", cookie);
            assertThat(page.statusCode()).isEqualTo(200);
            assertThat(page.body()).contains("devpulse server");

            var api = getWithCookie(running, "/api/health", cookie);
            assertThat(api.statusCode()).isEqualTo(200);
            assertThat(api.body()).contains("\"view\":\"health\"");
        }
    }

    @Test
    void disablesBrowserTokensOnlyForSameOriginRequestsWhenConfigured() throws Exception {
        var settings =
                new ServerSettings("127.0.0.1", 0, directory.resolve("server.json"), directory);

        try (var running = ServerBootstrap.start(ServerContext.open(settings), true)) {
            assertThat(running.token()).isNull();
            assertThat(getByToken(running, "/").statusCode()).isEqualTo(200);
            assertThat(getByToken(running, "/api/health").statusCode()).isEqualTo(200);
            assertThat(getByToken(running, "/api/session/token").statusCode()).isEqualTo(404);

            var base = "http://127.0.0.1:" + running.port();
            var client = HttpClient.newHttpClient();
            var sameOrigin =
                    HttpRequest.newBuilder(URI.create(base + "/api/health"))
                            .header("Origin", base)
                            .header("Sec-Fetch-Site", "same-origin")
                            .GET()
                            .build();
            assertThat(client.send(sameOrigin, HttpResponse.BodyHandlers.ofString()).statusCode())
                    .isEqualTo(200);

            var crossSite =
                    HttpRequest.newBuilder(URI.create(base + "/api/health"))
                            .header("Origin", "http://evil.example")
                            .header("Sec-Fetch-Site", "cross-site")
                            .GET()
                            .build();
            var refused = client.send(crossSite, HttpResponse.BodyHandlers.ofString());
            assertThat(refused.statusCode()).isEqualTo(403);
            assertThat(refused.body()).contains("CROSS_SITE_BLOCKED");

            var originOnly =
                    HttpRequest.newBuilder(URI.create(base + "/api/health"))
                            .header("Origin", "http://evil.example")
                            .GET()
                            .build();
            assertThat(client.send(originOnly, HttpResponse.BodyHandlers.ofString()).statusCode())
                    .isEqualTo(403);

            var unsafeWithoutHeader =
                    HttpRequest.newBuilder(URI.create(base + "/api/runs"))
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString("{}"))
                            .build();
            var unsafeResponse =
                    client.send(unsafeWithoutHeader, HttpResponse.BodyHandlers.ofString());
            assertThat(unsafeResponse.statusCode()).isEqualTo(403);
            assertThat(unsafeResponse.body()).contains("CLIENT_HEADER_REQUIRED");
        }
    }

    @Test
    void servesTheOpenApiDocumentWithoutCredentials() throws Exception {
        var settings =
                new ServerSettings("127.0.0.1", 0, directory.resolve("server.json"), directory);

        try (var running = start(settings)) {
            var spec = getByToken(running, "/openapi.json");

            assertThat(spec.statusCode()).isEqualTo(200);
            assertThat(spec.body())
                    .contains("\"openapi\"")
                    .contains("devpulse server API")
                    .contains("/api/health")
                    .contains("/api/workflows")
                    .contains("/api/workflows/{id}")
                    .contains(Auth.TOKEN_PATH)
                    .contains("devpulse_session")
                    .contains("X-Devpulse-Client")
                    .contains("\"security\"");

            var page = getByToken(running, "/openapi.html");
            assertThat(page.statusCode()).isEqualTo(200);

            // The documentation is public; the API it describes is not.
            assertThat(get(running, "/api/health", null).statusCode()).isEqualTo(401);
        }
    }

    @Test
    void issuesTheBootTokenToALocalClientHeader() throws Exception {
        var settings =
                new ServerSettings("127.0.0.1", 0, directory.resolve("server.json"), directory);

        try (var running = start(settings)) {
            var response = get(running, Auth.TOKEN_PATH, "test");

            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(response.body()).contains(running.token());
            assertThat(response.headers().firstValue("Cache-Control").orElseThrow())
                    .isEqualTo("no-store");
            assertThat(response.headers().allValues("Set-Cookie"))
                    .anyMatch(cookie -> cookie.contains("devpulse_session="));

            var missingHeader = get(running, Auth.TOKEN_PATH, null);
            assertThat(missingHeader.statusCode()).isEqualTo(403);
            assertThat(missingHeader.body()).contains("CLIENT_HEADER_REQUIRED");
        }
    }

    @Test
    void recordsItsPortInTheStateFile() throws Exception {
        var stateFile = directory.resolve("server.json");
        var settings = new ServerSettings("127.0.0.1", 0, stateFile, directory);

        try (var running = start(settings)) {
            var state = ServerState.read(stateFile).orElseThrow();

            assertThat(state.port()).isEqualTo(running.port());
            assertThat(state.bootId()).isEqualTo(running.bootId());
        }
    }
}
