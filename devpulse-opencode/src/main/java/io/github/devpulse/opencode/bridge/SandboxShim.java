package io.github.devpulse.opencode.bridge;

import static io.github.devpulse.opencode.bridge.BridgeCodec.MAPPER;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;

/** Runs inside the sandbox: file commands in, opencode HTTP/SSE out. */
public final class SandboxShim implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(SandboxShim.class);

    private final FileBridgeChannel channel;
    private final OpencodeApi api;
    private final AtomicBoolean running = new AtomicBoolean(true);
    private final ReentrantLock permissionLock = new ReentrantLock();
    private volatile ShimBinding binding;
    private volatile Thread follower;

    public SandboxShim(FileBridgeChannel channel, OpencodeApi api) {
        this.channel = channel;
        this.api = api;
    }

    public static void run(Path root, String channelId, URI url) throws Exception {
        String password = System.getenv("OPENCODE_PASSWORD");
        if (password == null || password.isBlank()) {
            throw new IllegalArgumentException("set OPENCODE_PASSWORD in the sandbox environment");
        }
        var api = new DirectOpencodeApi(url, password);
        try (var shim =
                new SandboxShim(
                        FileBridgeChannel.open(root, channelId, FileBridgeChannel.Role.SANDBOX),
                        api)) {
            shim.run();
        }
    }

    public void run() throws IOException, InterruptedException {
        binding = ShimBinding.load(channel.shimBinding());
        if (binding != null) {
            startFollower();
        }
        while (running.get()) {
            FileBridgeChannel.Batch batch;
            try {
                batch = channel.receive();
            } catch (IOException exception) {
                if (running.get()) {
                    LOGGER.warn("bridge read failed: {}", exception.getMessage());
                    Thread.sleep(50);
                }
                continue;
            }
            for (var delivery : batch.deliveries()) {
                if (!running.get()) {
                    return;
                }
                BridgeEnvelope command = delivery.envelope();
                try {
                    if (delivery.invalid()) {
                        event("bridge.error", null, command.data());
                    } else {
                        handle(command);
                    }
                    channel.commit(delivery);
                } catch (IOException exception) {
                    if (running.get()) {
                        throw exception;
                    }
                    return;
                }
            }
            Thread.sleep(50);
        }
    }

    private void handle(BridgeEnvelope command) throws IOException, InterruptedException {
        if (!"permission.reply".equals(command.kind())) {
            execute(command);
            return;
        }
        permissionLock.lockInterruptibly();
        try {
            execute(command);
        } finally {
            permissionLock.unlock();
        }
    }

    private void execute(BridgeEnvelope command) throws IOException, InterruptedException {
        String replyKind = null;
        JsonNode reply = command.data();
        ShimBinding created = null;
        try {
            boolean replayedCreate =
                    "session.create".equals(command.kind())
                            && binding != null
                            && command.id().equals(binding.commandId());
            if (!replayedCreate
                    && command.expiresAt() != null
                    && System.currentTimeMillis() >= command.expiresAt()) {
                throw new IllegalArgumentException("command expired before execution");
            }
            switch (command.kind()) {
                case "session.create" -> {
                    if (binding == null) {
                        var session =
                                api.createSession(
                                        command.data().path("title").asText(null),
                                        command.data().path("directory").asText(null));
                        created =
                                new ShimBinding(
                                        command.id(),
                                        session.id(),
                                        session.title(),
                                        command.data().path("directory").asText(null));
                    } else if (!replayedCreate) {
                        throw new IllegalStateException("channel already bound; use a new channel");
                    }
                }
                case "prompt" -> prompt(command);
                case "interrupt" -> api.interrupt(requireSession(command));
                case "permission.reply" -> {
                    String requestId = command.data().path("requestID").asText("");
                    api.replyPermission(
                            requireSession(command),
                            requestId,
                            command.data().path("decision").asText(""),
                            command.data().path("message").asText(null));
                    replyKind = "permission.result";
                    reply =
                            MAPPER.createObjectNode()
                                    .put("requestID", requestId)
                                    .put("status", "ok");
                }
                case "ping" -> replyKind = "pong";
                default -> throw new IllegalArgumentException("unknown command " + command.kind());
            }
        } catch (IOException | RuntimeException exception) {
            LOGGER.warn("command {} failed: {}", command.kind(), exception.getMessage());
            event(
                    "bridge.error",
                    command.id(),
                    MAPPER.createObjectNode()
                            .put("command", command.kind())
                            .put(
                                    "message",
                                    exception.getMessage() == null
                                            ? "command failed"
                                            : exception.getMessage()));
            return;
        }
        if (created != null) {
            created.save(channel.shimBinding());
            binding = created;
        }
        if ("session.create".equals(command.kind())) {
            event(
                    "session.created",
                    command.id(),
                    MAPPER.createObjectNode()
                            .put("sessionId", binding.sessionId())
                            .put("title", binding.title()));
            startFollower();
        } else if (replyKind != null) {
            event(replyKind, command.id(), reply);
        }
    }

    private void prompt(BridgeEnvelope command) throws IOException, InterruptedException {
        String session = requireSession(command);
        String text = command.data().path("text").asText("");
        String delivery = command.data().path("delivery").asText(null);
        List<String> files = new java.util.ArrayList<>();
        for (JsonNode file : command.data().path("files")) {
            files.add(file.asText());
        }
        api.prompt(session, text, files, delivery);
    }

    private synchronized void startFollower() {
        if (!running.get() || (follower != null && follower.isAlive())) {
            return;
        }
        follower =
                Thread.ofVirtual()
                        .name("opencode-sse-" + channel.channel())
                        .start(this::followLoop);
    }

    private void followLoop() {
        while (running.get()) {
            try {
                String session = binding.sessionId();
                api.follow(
                        session,
                        binding.directory(),
                        () -> snapshotPermissions(session),
                        this::forwardEvent,
                        running::get);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return;
            } catch (IOException | RuntimeException exception) {
                LOGGER.warn("opencode event stream ended: {}", exception.getMessage());
            }
            if (!running.get()) {
                return;
            }
            try {
                Thread.sleep(500);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private void snapshotPermissions(String session) throws IOException, InterruptedException {
        permissionLock.lockInterruptibly();
        try {
            var permissions =
                    api.permissions(session).stream()
                            .filter(p ->
                                    p.sessionId() == null
                                            || p.sessionId().isBlank()
                                            || p.sessionId().equals(session))
                            .toList();
            event("permission.snapshot", null, MAPPER.valueToTree(permissions));
        } finally {
            permissionLock.unlock();
        }
    }

    private void forwardEvent(OpencodeApi.SseEvent sse) {
        try {
            JsonNode data =
                    sse.data().isBlank() ? MAPPER.createObjectNode() : MAPPER.readTree(sse.data());
            event("opencode.event", null, data);
        } catch (JacksonException exception) {
            LOGGER.warn("could not forward opencode event: {}", exception.getMessage());
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private void event(String kind, String replyTo, JsonNode data) throws IOException {
        channel.send(
                BridgeEnvelope.event(
                        "evt-" + UUID.randomUUID(),
                        kind,
                        channel.channel(),
                        binding == null ? null : binding.sessionId(),
                        replyTo,
                        data));
    }

    private String requireSession(BridgeEnvelope command) {
        if (binding == null) {
            throw new IllegalStateException("create a session first");
        }
        if (!binding.sessionId().equals(command.session())) {
            throw new IllegalArgumentException("command session does not match channel binding");
        }
        return binding.sessionId();
    }

    @Override
    public void close() throws Exception {
        running.set(false);
        Thread activeFollower;
        synchronized (this) {
            activeFollower = follower;
        }
        try {
            if (activeFollower != null) {
                activeFollower.interrupt();
                activeFollower.join(1000);
            }
        } finally {
            channel.close();
        }
    }
}
