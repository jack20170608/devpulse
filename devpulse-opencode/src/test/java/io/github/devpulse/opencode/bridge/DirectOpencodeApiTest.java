package io.github.devpulse.opencode.bridge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class DirectOpencodeApiTest {
    private HttpServer server;

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void drivesSessionsPermissionsAndEvents() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(
                "/api/session",
                exchange -> {
                    if ("POST".equals(exchange.getRequestMethod())
                            && "/api/session".equals(exchange.getRequestURI().getPath())) {
                        respond(exchange, 200, "{\"data\":{\"id\":\"ses-1\"}}");
                        return;
                    }
                    respond(exchange, 404, "{}");
                });
        server.createContext("/api/session/ses-1/prompt", exchange -> respond(exchange, 200, "{}"));
        server.createContext(
                "/api/session/ses-1/permission",
                exchange -> {
                    if ("/api/session/ses-1/permission"
                            .equals(exchange.getRequestURI().getPath())) {
                        respond(
                                exchange,
                                200,
                                "{\"data\":[{\"id\":\"per-1\",\"sessionID\":\"ses-1\",\"action\":\"bash\","
                                        + "\"resources\":[\"rm -rf x\"],\"metadata\":{}}]}");
                    } else {
                        respond(exchange, 204, "");
                    }
                });
        server.createContext(
                "/api/session/ses-1/permission/per-1/reply",
                exchange -> respond(exchange, 204, ""));
        var eventQuery = new java.util.concurrent.atomic.AtomicReference<String>();
        server.createContext(
                "/api/event",
                exchange -> {
                    eventQuery.set(exchange.getRequestURI().getQuery());
                    exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
                    exchange.sendResponseHeaders(200, 0);
                    try (var out = exchange.getResponseBody()) {
                        out.write(
                                ("event: message\n"
                                                + "data: {\"type\":\"permission.asked\",\"data\":{\"id\":\"per-1\","
                                                + "\"sessionID\":\"ses-1\",\"action\":\"bash\","
                                                + "\"resources\":[\"rm -rf x\"]}}\n\n")
                                        .getBytes(StandardCharsets.UTF_8));
                    }
                });
        server.start();
        var api =
                new DirectOpencodeApi(
                        URI.create("http://127.0.0.1:" + server.getAddress().getPort()), "secret");
        assertThat(api.createSession("demo", "/workspace").id()).isEqualTo("ses-1");
        api.prompt("ses-1", "hello", List.of(), "steer");
        var permissions = api.permissions("ses-1");
        assertThat(permissions).hasSize(1);
        assertThat(permissions.getFirst().resources()).containsExactly("rm -rf x");
        api.replyPermission("ses-1", "per-1", "once", null);

        AtomicInteger events = new AtomicInteger();
        api.follow(
                "ses-1",
                "/workspace",
                () -> {},
                event -> events.incrementAndGet(),
                () -> events.get() == 0);
        assertThat(events.get()).isEqualTo(1);
        assertThat(eventQuery.get()).contains("location[directory]=/workspace");
        var consumerFailure = new IllegalStateException("consumer failed");
        assertSame(
                consumerFailure,
                assertThrows(
                        IllegalStateException.class,
                        () ->
                                api.follow(
                                        "ses-1",
                                        "/workspace",
                                        () -> {},
                                        event -> {
                                            throw consumerFailure;
                                        },
                                        () -> true)));
    }

    @Test
    void onlyForwardsChatTextForTheRequestedSession() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(
                "/api/event",
                exchange ->
                        respond(
                                exchange,
                                200,
                                "data: {\"type\":\"session.text.delta\",\"data\":{\"delta\":\"unowned\"}}\n\n"
                                        + "data: {\"type\":\"session.text.delta\",\"data\":{\"sessionID\":\"other\"}}\n\n"
                                        + "data: {\"type\":\"session.text.delta\",\"data\":{\"sessionID\":\"mine\",\"delta\":\"hello\"}}\n\n"));
        server.start();
        var api =
                new DirectOpencodeApi(
                        URI.create("http://127.0.0.1:" + server.getAddress().getPort()), "");
        var events = new java.util.ArrayList<String>();
        api.follow("mine", "/workspace", () -> {}, event -> events.add(event.data()), () -> true);
        assertThat(events).singleElement().asString().contains("hello");
    }

    @Test
    void refusesPlainHttpToNonLoopback() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new DirectOpencodeApi(URI.create("http://example.invalid:4096"), "secret"));
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (var out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }
}
