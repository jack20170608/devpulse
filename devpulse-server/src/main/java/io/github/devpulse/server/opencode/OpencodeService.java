package io.github.devpulse.server.opencode;

import io.github.devpulse.opencode.bridge.BridgeEnvelope;
import io.github.devpulse.opencode.bridge.DirectOpencodeApi;
import io.github.devpulse.opencode.bridge.FileBridgeChannel;
import io.github.devpulse.opencode.bridge.HostBridge;
import io.github.devpulse.opencode.bridge.OpencodeApi;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.JsonNodeFactory;

/** Owns opencode sessions in direct or file-bridge mode. */
public final class OpencodeService implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(OpencodeService.class);
    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final int MAX_EVENTS = 2000;

    private final OpencodeConfig initial;
    private final Function<OpencodeConfig, OpencodeApi> apiFactory;
    private final Map<String, SessionState> sessions = new ConcurrentHashMap<>();
    private final AtomicBoolean closed = new AtomicBoolean();
    private volatile OpencodeConfig.Mode mode;
    private volatile String lastError;

    public OpencodeService(OpencodeConfig config) {
        this(config, value -> new DirectOpencodeApi(value.url(), value.password()));
    }

    OpencodeService(OpencodeConfig config, Function<OpencodeConfig, OpencodeApi> apiFactory) {
        this.initial = config;
        this.apiFactory = apiFactory;
        this.mode = config.mode();
    }

    public record Status(
            String mode, int sessions, String url, String bridgeRoot, String lastError) {}

    public record SessionView(
            String id,
            String opencodeSessionId,
            String title,
            String workspace,
            String state,
            String mode,
            long createdAt,
            String lastError) {}

    public record CreateRequest(String title, String directory, String channel, String workspace) {}

    public record PromptRequest(String text, List<String> files, String delivery) {}

    public record ReplyRequest(String decision, String message) {}

    public record ModeRequest(String mode) {}

    public record EventView(long seq, String kind, JsonNode data) {}

    public record PermissionView(
            String requestId,
            String sessionId,
            String action,
            List<String> resources,
            JsonNode metadata,
            JsonNode source,
            String message,
            long createdAt) {}

    public Status status() {
        return new Status(
                mode.name().toLowerCase(),
                sessions.size(),
                initial.url().toString(),
                initial.bridgeRoot().toString(),
                lastError);
    }

    public List<SessionView> list() {
        return sessions.values().stream()
                .sorted(Comparator.comparingLong(SessionState::createdAt))
                .map(SessionState::view)
                .toList();
    }

    public SessionView create(CreateRequest request) {
        if (request == null || request.title() == null || request.title().isBlank()) {
            throw new IllegalArgumentException("title must not be blank");
        }
        String id =
                request.channel() == null || request.channel().isBlank()
                        ? "ch-" + UUID.randomUUID()
                        : request.channel();
        SessionState state = new SessionState(id, request, mode);
        if (sessions.putIfAbsent(id, state) != null) {
            throw new IllegalArgumentException("opencode channel already exists: " + id);
        }
        try {
            if (state.mode == OpencodeConfig.Mode.DIRECT) {
                var api = direct();
                var info = api.createSession(request.title(), state.directory);
                state.opencodeId = info.id();
                state.direct = api;
                startDirectFollower(state);
            } else {
                var bridge = HostBridge.open(initial.bridgeRoot(), id);
                state.bridge = bridge;
                state.opencodeId = bridge.createSession(request.title(), request.directory());
                startBridgePoller(state);
            }
            return state.view();
        } catch (IOException | InterruptedException | RuntimeException exception) {
            if (exception instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            lastError = exception.getMessage();
            state.stop();
            if (state.bridge != null) {
                try {
                    state.bridge.close();
                } catch (IOException failure) {
                    exception.addSuppressed(failure);
                }
            }
            sessions.remove(id, state);
            if (exception instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException(
                    "Could not create the opencode session: " + exception.getMessage(), exception);
        }
    }

    public void prompt(String sessionId, PromptRequest request) {
        SessionState state = require(sessionId);
        if (request == null || request.text() == null || request.text().isBlank()) {
            throw new IllegalArgumentException("text must not be blank");
        }
        try {
            // The first reply can arrive before the prompt POST returns.
            if (state.mode == OpencodeConfig.Mode.DIRECT
                    && !state.streamReady.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("OpenCode event stream is not connected");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted waiting for OpenCode", exception);
        }
        state.append(
                JsonNodeFactory.instance.objectNode().put("text", request.text()), "chat.user");
        try {
            if (state.mode == OpencodeConfig.Mode.DIRECT) {
                state.direct.prompt(
                        state.opencodeId, request.text(), request.files(), request.delivery());
            } else {
                state.bridge.prompt(request.text(), request.files(), request.delivery());
            }
        } catch (IOException | InterruptedException | RuntimeException exception) {
            state.append(JsonNodeFactory.instance.objectNode(), "chat.send.failed");
            if (exception instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw new IllegalStateException(
                    "Could not send the prompt: " + exception.getMessage(), exception);
        }
    }

    public void interrupt(String sessionId) {
        SessionState state = require(sessionId);
        try {
            if (state.mode == OpencodeConfig.Mode.DIRECT) {
                state.direct.interrupt(state.opencodeId);
            } else {
                state.bridge.interrupt();
            }
        } catch (IOException | InterruptedException exception) {
            if (exception instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw new IllegalStateException(
                    "Could not interrupt the session: " + exception.getMessage(), exception);
        }
    }

    public List<EventView> events(String sessionId, long after, int limit) {
        return require(sessionId).events(after, Math.max(1, Math.min(limit, 1000)));
    }

    public List<PermissionView> permissions() {
        return sessions.values().stream()
                .flatMap(state -> state.permissions.values().stream())
                .sorted(Comparator.comparingLong(PermissionView::createdAt))
                .toList();
    }

    public void replyPermission(String sessionId, String requestId, ReplyRequest request) {
        SessionState state = require(sessionId);
        if (request == null || request.decision() == null) {
            throw new IllegalArgumentException("decision is required");
        }
        try {
            if (state.mode == OpencodeConfig.Mode.DIRECT) {
                state.direct.replyPermission(
                        state.opencodeId, requestId, request.decision(), request.message());
                state.completePermission(requestId);
            } else {
                state.bridge.replyPermission(requestId, request.decision(), request.message());
            }
        } catch (IOException | InterruptedException exception) {
            if (exception instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw new IllegalStateException(
                    "Could not reply to the permission: " + exception.getMessage(), exception);
        }
    }

    public Status setMode(String requested) {
        OpencodeConfig.Mode next;
        try {
            next = OpencodeConfig.Mode.valueOf(requested.toUpperCase());
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException("mode must be direct or bridge");
        }
        mode = next;
        return status();
    }

    private OpencodeApi direct() {
        return apiFactory.apply(initial);
    }

    private SessionState require(String id) {
        SessionState state = sessions.get(id);
        if (state == null) {
            throw new IllegalArgumentException("unknown opencode session " + id);
        }
        return state;
    }

    private void startDirectFollower(SessionState state) {
        state.worker =
                Thread.ofVirtual()
                        .name("opencode-direct-" + state.id)
                        .start(() -> followDirect(state));
    }

    private void followDirect(SessionState state) {
        while (state.running.get() && !closed.get()) {
            try {
                state.direct.follow(
                        state.opencodeId,
                        state.directory,
                        () -> {
                            state.streamReady.countDown();
                            refreshPermissions(state);
                        },
                        sse -> {
                            JsonNode event = parse(sse.data());
                            if (event == null) {
                                return;
                            }
                            state.append(event, sse.event());
                        },
                        state.running::get);
            } catch (Exception exception) {
                if (!state.running.get() || closed.get()) {
                    return;
                }
                LOGGER.debug("direct event stream ended: {}", exception.getMessage());
            }
            refreshPermissions(state);
            sleep();
        }
    }

    private void startBridgePoller(SessionState state) {
        state.worker =
                Thread.ofVirtual()
                        .name("opencode-bridge-" + state.id)
                        .start(() -> pollBridge(state));
    }

    private void pollBridge(SessionState state) {
        long processed = -1;
        while (state.running.get() && !closed.get()) {
            try {
                FileBridgeChannel.Batch batch = state.bridge.receive();
                for (var delivery : batch.deliveries()) {
                    if (delivery.seq() <= processed) {
                        continue;
                    }
                    BridgeEnvelope envelope = delivery.envelope();
                    if ("opencode.event".equals(envelope.kind())) {
                        state.append(envelope.data(), "opencode");
                    } else if ("permission.snapshot".equals(envelope.kind())) {
                        state.replacePermissions(envelope.data());
                    } else if ("permission.result".equals(envelope.kind())) {
                        state.completePermission(envelope.data().path("requestID").asText(""));
                    } else if ("bridge.error".equals(envelope.kind())) {
                        state.append(
                                JsonNodeFactory.instance
                                        .objectNode()
                                        .put("type", "bridge.error")
                                        .put("replyTo", envelope.replyTo())
                                        .set("data", envelope.data()),
                                "bridge.error");
                    }
                    processed = delivery.seq();
                }
                state.bridge.commit(batch);
            } catch (IOException exception) {
                state.lastError = exception.getMessage();
            }
            sleep();
        }
    }

    private void refreshPermissions(SessionState state) {
        try {
            for (OpencodeApi.PermissionRequest permission :
                    state.direct.permissions(state.opencodeId)) {
                state.putPermission(permission);
            }
        } catch (Exception ignored) {
            // The stream retry remains the primary path; a missing refresh is recoverable.
        }
    }

    private static JsonNode parse(String json) {
        try {
            return MAPPER.readTree(json);
        } catch (Exception exception) {
            return null;
        }
    }

    private static void sleep() {
        try {
            Thread.sleep(Duration.ofMillis(100));
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        sessions.values().forEach(SessionState::stop);
        for (SessionState state : sessions.values()) {
            if (state.bridge != null) {
                try {
                    state.bridge.close();
                } catch (IOException exception) {
                    LOGGER.debug("could not close bridge {}: {}", state.id, exception.getMessage());
                }
            }
        }
        sessions.clear();
    }

    private static final class SessionState {
        private final String id;
        private final String title;
        private final String workspace;
        private final String directory;
        private final OpencodeConfig.Mode mode;
        private final long createdAt = Instant.now().toEpochMilli();
        private final AtomicBoolean running = new AtomicBoolean(true);
        private final CountDownLatch streamReady = new CountDownLatch(1);
        private final AtomicLong eventSeq = new AtomicLong();
        private final Deque<EventView> events = new ArrayDeque<>();
        private final Map<String, PermissionView> permissions = new ConcurrentHashMap<>();
        private volatile String opencodeId;
        private volatile String state = "IDLE";
        private volatile String lastError;
        private volatile OpencodeApi direct;
        private volatile HostBridge bridge;
        private volatile Thread worker;

        private SessionState(String id, CreateRequest request, OpencodeConfig.Mode mode) {
            this.id = id;
            this.title = request.title();
            this.mode = mode;
            // A bridge directory belongs to the sandbox, not the host workspace tree.
            if (mode == OpencodeConfig.Mode.BRIDGE) {
                workspace = request.workspace();
                directory = request.directory();
            } else {
                workspace = request.workspace() == null ? request.directory() : request.workspace();
                directory = workspace;
            }
        }

        private long createdAt() {
            return createdAt;
        }

        private SessionView view() {
            return new SessionView(
                    id,
                    opencodeId,
                    title,
                    workspace,
                    state,
                    mode.name().toLowerCase(),
                    createdAt,
                    lastError);
        }

        private synchronized void append(JsonNode event, String fallbackKind) {
            String kind = event.path("type").asText(fallbackKind);
            long seq = eventSeq.incrementAndGet();
            events.addLast(new EventView(seq, kind, event));
            while (events.size() > MAX_EVENTS) {
                events.removeFirst();
            }
            if (kind.endsWith("execution.started")) {
                state = "RUNNING";
            } else if (kind.endsWith("execution.succeeded")
                    || kind.endsWith("execution.failed")
                    || kind.endsWith("execution.interrupted")) {
                state = "IDLE";
            } else if ("permission.asked".equals(kind)) {
                state = "WAITING_PERMISSION";
                JsonNode data = event.path("data");
                put(data);
            } else if ("permission.replied".equals(kind)) {
                completePermission(event.path("data").path("requestID").asText(""));
            }
        }

        private void put(JsonNode data) {
            List<String> resources = new ArrayList<>();
            data.path("resources").forEach(node -> resources.add(node.asText()));
            permissions.put(
                    data.path("id").asText(""),
                    new PermissionView(
                            data.path("id").asText(""),
                            data.path("sessionID").asText(opencodeId),
                            data.path("action").asText(""),
                            List.copyOf(resources),
                            data.path("metadata"),
                            data.path("source"),
                            data.path("message").asText(""),
                            Instant.now().toEpochMilli()));
        }

        private void putPermission(OpencodeApi.PermissionRequest permission) {
            permissions.put(
                    permission.id(),
                    new PermissionView(
                            permission.id(),
                            permission.sessionId(),
                            permission.action(),
                            permission.resources(),
                            permission.metadata(),
                            permission.source(),
                            permission.message(),
                            Instant.now().toEpochMilli()));
        }

        private synchronized void completePermission(String requestId) {
            permissions.remove(requestId);
            if (permissions.isEmpty() && "WAITING_PERMISSION".equals(state)) {
                state = "RUNNING";
            }
        }

        private synchronized void replacePermissions(JsonNode snapshot) {
            if (!snapshot.isArray()) {
                return;
            }
            var pending = new HashSet<String>();
            for (JsonNode permission : snapshot) {
                String id = permission.path("id").asText("");
                if (!id.isBlank()) {
                    put(permission);
                    pending.add(id);
                }
            }
            permissions.keySet().retainAll(pending);
            if (!pending.isEmpty()) {
                state = "WAITING_PERMISSION";
            } else if ("WAITING_PERMISSION".equals(state)) {
                state = "RUNNING";
            }
        }

        private synchronized List<EventView> events(long after, int limit) {
            List<EventView> result = new ArrayList<>();
            for (EventView event : events) {
                if (event.seq() > after) {
                    result.add(event);
                    if (result.size() >= limit) {
                        break;
                    }
                }
            }
            return result;
        }

        private void stop() {
            running.set(false);
            Thread thread = worker;
            if (thread != null) {
                thread.interrupt();
            }
        }
    }
}
