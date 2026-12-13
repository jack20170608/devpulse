package io.github.devpulse.opencode.bridge;

import static io.github.devpulse.opencode.bridge.BridgeCodec.MAPPER;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ProxySelector;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;

/** Direct HTTP client for the opencode serve API. */
public final class DirectOpencodeApi implements OpencodeApi {
    private final URI base;
    private final String authorization;
    private final HttpClient client;

    public DirectOpencodeApi(URI base, String password) {
        validateEndpoint(base);
        this.base =
                base.toString().endsWith("/")
                        ? URI.create(base.toString().substring(0, base.toString().length() - 1))
                        : base;
        this.authorization =
                "Basic "
                        + Base64.getEncoder()
                                .encodeToString(
                                        ("opencode:" + (password == null ? "" : password))
                                                .getBytes(StandardCharsets.UTF_8));
        var clientBuilder = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5));
        if ("http".equalsIgnoreCase(base.getScheme())) {
            clientBuilder.proxy(ProxySelector.of(null));
        }
        this.client = clientBuilder.build();
    }

    private static void validateEndpoint(URI uri) {
        String scheme = uri.getScheme();
        String host = uri.getHost();
        if (host == null
                || uri.getRawUserInfo() != null
                || uri.getRawQuery() != null
                || uri.getRawFragment() != null) {
            throw new IllegalArgumentException("invalid opencode server URL");
        }
        if (!"https".equalsIgnoreCase(scheme)
                && !("http".equalsIgnoreCase(scheme) && isLoopback(host))) {
            throw new IllegalArgumentException("opencode requires HTTPS for non-loopback URLs");
        }
    }

    private static boolean isLoopback(String host) {
        if ("localhost".equalsIgnoreCase(host)) {
            return true;
        }
        if (!host.matches("127(?:\\.[0-9]{1,3}){3}") && !host.startsWith("[")) {
            return false;
        }
        try {
            return InetAddress.getByName(host).isLoopbackAddress();
        } catch (UnknownHostException invalidAddress) {
            return false;
        }
    }

    @Override
    public SessionInfo createSession(String title, String directory)
            throws IOException, InterruptedException {
        Map<String, Object> body = new LinkedHashMap<>();
        if (title != null && !title.isBlank()) {
            body.put("title", title);
        }
        if (directory != null && !directory.isBlank()) {
            body.put("location", Map.of("directory", directory));
        }
        JsonNode response = request("POST", "/api/session", body);
        String id = response.path("data").path("id").asText("");
        if (id.isBlank()) {
            throw new IOException("opencode did not return a session id");
        }
        return new SessionInfo(id, title);
    }

    @Override
    public void prompt(String sessionId, String text, List<String> files, String delivery)
            throws IOException, InterruptedException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("text", text);
        if (files != null && !files.isEmpty()) {
            body.put("files", files.stream().map(uri -> Map.of("uri", uri)).toList());
        }
        if (delivery != null) {
            body.put("delivery", delivery);
        }
        request("POST", "/api/session/" + encode(sessionId) + "/prompt", body);
    }

    @Override
    public void interrupt(String sessionId) throws IOException, InterruptedException {
        request("POST", "/api/session/" + encode(sessionId) + "/interrupt?resume=false", Map.of());
    }

    @Override
    public List<PermissionRequest> permissions(String sessionId)
            throws IOException, InterruptedException {
        JsonNode response =
                request("GET", "/api/session/" + encode(sessionId) + "/permission", null);
        List<PermissionRequest> requests = new ArrayList<>();
        for (JsonNode node : response.path("data")) {
            requests.add(permission(node));
        }
        return requests;
    }

    @Override
    public void replyPermission(String sessionId, String requestId, String decision, String message)
            throws IOException, InterruptedException {
        if (!Set.of("once", "always", "reject").contains(decision)) {
            throw new IllegalArgumentException("invalid permission decision");
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("decision", decision);
        if (message != null && !message.isBlank()) {
            body.put("message", message);
        }
        request(
                "POST",
                "/api/session/" + encode(sessionId) + "/permission/" + encode(requestId) + "/reply",
                body);
    }

    @Override
    public JsonNode info() throws IOException, InterruptedException {
        return request("GET", "/api/info", null);
    }

    @Override
    public void follow(
            String sessionId,
            String directory,
            StreamReady ready,
            Consumer<SseEvent> consumer,
            BooleanSupplier running)
            throws IOException, InterruptedException {
        String location = directory;
        if (location == null || location.isBlank()) {
            location = sessionDirectory(sessionId);
        }
        String path = "/api/event";
        if (location != null && !location.isBlank()) {
            path += "?location[directory]=" + encode(location);
        }
        HttpRequest request =
                HttpRequest.newBuilder(URI.create(base + path))
                        .header("Authorization", authorization)
                        .header("Accept", "text/event-stream")
                        .GET()
                        .build();
        HttpResponse<InputStream> response =
                client.send(request, HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream stream = response.body();
                BufferedReader reader =
                        new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            if (response.statusCode() / 100 != 2) {
                throw new IOException(
                        "opencode event stream returned HTTP " + response.statusCode());
            }
            ready.connected();
            String event = "message";
            StringBuilder data = new StringBuilder();
            String line;
            while (running.getAsBoolean() && (line = reader.readLine()) != null) {
                if (line.isEmpty()) {
                    if (data.length() > 0) {
                        emit(sessionId, event, data.toString(), consumer);
                    }
                    event = "message";
                    data.setLength(0);
                    continue;
                }
                if (line.startsWith("event:")) {
                    event = line.substring(6).trim();
                } else if (line.startsWith("data:")) {
                    if (data.length() > 0) {
                        data.append('\n');
                    }
                    data.append(line.substring(5).trim());
                }
            }
            if (data.length() > 0) {
                emit(sessionId, event, data.toString(), consumer);
            }
        }
    }

    private static void emit(
            String sessionId, String event, String data, Consumer<SseEvent> consumer) {
        JsonNode node;
        try {
            node = MAPPER.readTree(data);
        } catch (JacksonException invalid) {
            return;
        }
        String owner = node.path("data").path("sessionID").asText("");
        // The shared stream also carries global notifications, but chat text must have an owner.
        boolean text = node.path("type").asText(event).startsWith("session.text.");
        if (sessionId.equals(owner) || (owner.isBlank() && !text)) {
            consumer.accept(new SseEvent(event, data));
        }
    }

    private String sessionDirectory(String sessionId) {
        try {
            JsonNode response = request("GET", "/api/session/" + encode(sessionId), null);
            return response.path("data").path("location").path("directory").asText("");
        } catch (IOException | InterruptedException | RuntimeException exception) {
            if (exception instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            return "";
        }
    }

    private JsonNode request(String method, String path, Map<String, Object> body)
            throws IOException, InterruptedException {
        HttpRequest.Builder builder =
                HttpRequest.newBuilder(URI.create(base + path))
                        .header("Authorization", authorization)
                        .header("Accept", "application/json")
                        .timeout(Duration.ofSeconds(30));
        if (body == null) {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            builder.header("Content-Type", "application/json")
                    .method(
                            method,
                            HttpRequest.BodyPublishers.ofString(MAPPER.writeValueAsString(body)));
        }
        HttpResponse<String> response =
                client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() / 100 != 2) {
            throw new IOException(
                    "opencode returned HTTP " + response.statusCode() + ": " + response.body());
        }
        if (response.body() == null || response.body().isBlank()) {
            return MAPPER.readTree("{}");
        }
        return MAPPER.readTree(response.body());
    }

    private static PermissionRequest permission(JsonNode node) {
        List<String> resources = new ArrayList<>();
        for (JsonNode resource : node.path("resources")) {
            resources.add(resource.asText());
        }
        return new PermissionRequest(
                node.path("id").asText(""),
                node.path("sessionID").asText(""),
                node.path("action").asText(""),
                List.copyOf(resources),
                node.path("metadata"),
                node.path("source"),
                node.path("message").isMissingNode() ? null : node.path("message").asText(""));
    }

    private static String encode(String value) {
        return java.net.URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
