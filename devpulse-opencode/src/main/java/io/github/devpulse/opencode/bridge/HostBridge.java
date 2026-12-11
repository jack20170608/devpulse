package io.github.devpulse.opencode.bridge;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * Host-side view of one per-session bridge channel. It only appends commands and reads events; it
 * never talks to opencode directly.
 */
public final class HostBridge implements AutoCloseable {
    private static final Duration COMMAND_TTL = Duration.ofSeconds(30);
    private final FileBridgeChannel channel;
    private final ReentrantLock createLock = new ReentrantLock();
    private volatile String session;

    private HostBridge(FileBridgeChannel channel) {
        this.channel = channel;
    }

    public static HostBridge open(Path root, String channelId) throws IOException {
        return new HostBridge(FileBridgeChannel.open(root, channelId, FileBridgeChannel.Role.HOST));
    }

    public String channelId() {
        return channel.channel();
    }

    public String createSession(String title, String directory)
            throws IOException, InterruptedException {
        return createSession(title, directory, COMMAND_TTL);
    }

    String createSession(String title, String directory, Duration timeout)
            throws IOException, InterruptedException {
        createLock.lockInterruptibly();
        try {
            return awaitCreation(title, directory, timeout);
        } finally {
            createLock.unlock();
        }
    }

    private String awaitCreation(String title, String directory, Duration timeout)
            throws IOException, InterruptedException {
        String id = "cmd-" + UUID.randomUUID();
        var data = JsonNodeFactory.instance.objectNode();
        if (title != null) {
            data.put("title", title);
        }
        if (directory != null) {
            data.put("directory", directory);
        }
        long deadline = System.nanoTime() + timeout.toNanos();
        LogPosition scan = channel.cursorPosition();
        channel.send(
                BridgeEnvelope.command(
                        id,
                        "session.create",
                        channelId(),
                        null,
                        Instant.now().plus(timeout).toEpochMilli(),
                        data));
        // The reply scan has its own position; only the event consumer commits the journal.
        while (System.nanoTime() - deadline < 0) {
            FileBridgeChannel.Batch batch = channel.readFrom(scan);
            for (var delivery : batch.deliveries()) {
                scan = delivery.next();
                BridgeEnvelope event = delivery.envelope();
                if (!id.equals(event.replyTo())) {
                    continue;
                }
                if ("bridge.error".equals(event.kind())) {
                    throw new IOException(
                            event.data().path("message").asText("shim command failed"));
                }
                if ("session.created".equals(event.kind())) {
                    String created = event.data().path("sessionId").asText();
                    if (created.isBlank()) {
                        throw new IOException("shim returned an empty session id");
                    }
                    session = created;
                    return created;
                }
            }
            if (batch.deliveries().isEmpty()) {
                long remaining = deadline - System.nanoTime();
                if (remaining > 0) {
                    Thread.sleep(
                            Duration.ofNanos(Math.min(Duration.ofMillis(50).toNanos(), remaining)));
                }
            }
        }
        throw new IOException("timed out waiting for the sandbox session");
    }

    public void prompt(String text, List<String> files, String delivery) throws IOException {
        requireSession();
        var data = JsonNodeFactory.instance.objectNode();
        data.put("text", text);
        if (files != null && !files.isEmpty()) {
            var array = data.putArray("files");
            files.forEach(array::add);
        }
        if (delivery != null) {
            data.put("delivery", delivery);
        }
        channel.send(
                BridgeEnvelope.command(
                        "cmd-" + UUID.randomUUID(),
                        "prompt",
                        channelId(),
                        session,
                        expiresAt(),
                        data));
    }

    public void interrupt() throws IOException {
        requireSession();
        channel.send(
                BridgeEnvelope.command(
                        "cmd-" + UUID.randomUUID(),
                        "interrupt",
                        channelId(),
                        session,
                        expiresAt(),
                        JsonNodeFactory.instance.objectNode()));
    }

    public void replyPermission(String requestId, String decision, String message)
            throws IOException {
        requireSession();
        var data = JsonNodeFactory.instance.objectNode();
        data.put("requestID", requestId);
        data.put("decision", decision);
        if (message != null) {
            data.put("message", message);
        }
        channel.send(
                BridgeEnvelope.command(
                        "cmd-" + UUID.randomUUID(),
                        "permission.reply",
                        channelId(),
                        session,
                        expiresAt(),
                        data));
    }

    public FileBridgeChannel.Batch receive() throws IOException {
        return channel.receive();
    }

    public void commit(FileBridgeChannel.Batch batch) throws IOException {
        channel.commit(batch);
    }

    public String session() {
        return session;
    }

    private static long expiresAt() {
        return Instant.now().plus(COMMAND_TTL).toEpochMilli();
    }

    private void requireSession() {
        if (session == null || session.isBlank()) {
            throw new IllegalStateException("create a session first");
        }
    }

    @Override
    public void close() throws IOException {
        channel.close();
    }
}
