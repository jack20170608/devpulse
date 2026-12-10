package io.github.devpulse.opencode.bridge;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Direct HTTP client for the opencode serve API. */
public final class DirectOpencodeApi implements OpencodeApi {
    private static final JsonMapper MAPPER =
            JsonMapper.builder()
                    .changeDefaultPropertyInclusion(
                            inclusion -> inclusion.withValueInclusion(JsonInclude.Include.NON_NULL))
                    .build();

    private final URI base;
    private final String authorization;
    private final HttpClient client;

    public DirectOpencodeApi(URI base, String password) {
        this.base =
                base.toString().endsWith("/")
                        ? URI.create(base.toString().substring(0, base.toString().length() - 1))
                        : base;
        this.authorization =
                "Basic "
                        + Base64.getEncoder()
                                .encodeToString(
                                        ("opencode:" + password).getBytes(StandardCharsets.UTF_8));
        this.client =
                HttpClient.newBuilder()
                        .connectTimeout(Duration.ofSeconds(5))
                        .followRedirects(HttpClient.Redirect.NORMAL)
                        .build();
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
            String sessionId, long after, Consumer<SseEvent> consumer, BooleanSupplier running)
            throws IOException, InterruptedException {
        HttpRequest request =
                HttpRequest.newBuilder(URI.create(base + "/api/event"))
                        .header("Authorization", authorization)
                        .header("Accept", "text/event-stream")
                        .GET()
                        .build();
        HttpResponse<InputStream> response =
                client.send(request, HttpResponse.BodyHandlers.ofInputStream());
        if (response.statusCode() / 100 != 2) {
            String body = new String(response.body().readAllBytes(), StandardCharsets.UTF_8);
            throw new IOException(
                    "opencode event stream returned HTTP " + response.statusCode() + ": " + body);
        }
        try (InputStream stream = response.body();
                BufferedReader reader =
                        new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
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
        try {
            JsonNode node = MAPPER.readTree(data);
            String owner = node.path("data").path("sessionID").asText("");
            if (!owner.isBlank() && !sessionId.equals(owner)) {
                return;
            }
            consumer.accept(new SseEvent(event, data));
        } catch (Exception ignored) {
            // A malformed event is not allowed to kill the stream.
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
            builder.GET();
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
