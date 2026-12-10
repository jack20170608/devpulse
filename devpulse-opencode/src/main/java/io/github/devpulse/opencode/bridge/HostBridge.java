package io.github.devpulse.opencode.bridge;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * Host-side view of one per-session bridge channel. It only appends commands and reads events; it
 * never talks to opencode directly.
 */
public final class HostBridge implements AutoCloseable {
    private final FileBridgeChannel channel;
    private String session;

    private HostBridge(FileBridgeChannel channel) {
        this.channel = channel;
    }

    public static HostBridge open(Path root, String channelId) throws IOException {
        return new HostBridge(FileBridgeChannel.open(root, channelId, FileBridgeChannel.Role.HOST));
    }

    public String channelId() {
        return channel.channel();
    }

    public synchronized String createSession(String title, String directory)
            throws IOException, InterruptedException {
        String id = "cmd-" + UUID.randomUUID();
        var data = JsonNodeFactory.instance.objectNode();
        if (title != null) {
            data.put("title", title);
        }
        if (directory != null) {
            data.put("directory", directory);
        }
        channel.send(BridgeEnvelope.command(id, "session.create", channelId(), null, data));
        Instant deadline = Instant.now().plus(Duration.ofSeconds(30));
        while (Instant.now().isBefore(deadline)) {
            FileBridgeChannel.Batch batch = channel.receive();
            for (BridgeEnvelope event : batch.envelopes()) {
                if ("session.created".equals(event.kind())) {
                    session = event.data().path("sessionId").asText();
                    channel.commit(batch);
                    if (session.isBlank()) {
                        throw new IOException("shim returned an empty session id");
                    }
                    return session;
                }
            }
            channel.commit(batch);
            Thread.sleep(50);
        }
        throw new IOException("timed out waiting for the sandbox session");
    }

    public synchronized void prompt(String text, List<String> files, String delivery)
            throws IOException {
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
                        "cmd-" + UUID.randomUUID(), "prompt", channelId(), session, data));
    }

    public synchronized void interrupt() throws IOException {
        requireSession();
        channel.send(
                BridgeEnvelope.command(
                        "cmd-" + UUID.randomUUID(),
                        "interrupt",
                        channelId(),
                        session,
                        JsonNodeFactory.instance.objectNode()));
    }

    public synchronized void replyPermission(String requestId, String decision, String message)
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
                        data));
    }

    public synchronized FileBridgeChannel.Batch receive() throws IOException {
        return channel.receive();
    }

    public void commit(FileBridgeChannel.Batch batch) throws IOException {
        channel.commit(batch);
    }

    public synchronized String session() {
        return session;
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
