package io.github.devpulse.opencode.bridge;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * One bidirectional host/sandbox channel. Each direction has exactly one writer and one reader; the
 * two directions never share a log or a cursor file.
 */
public final class FileBridgeChannel implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(FileBridgeChannel.class);

    public enum Role {
        HOST,
        SANDBOX
    }

    private static final long SEGMENT_BYTES = 64L * 1024 * 1024;
    private static final int READ_RECORDS = 128;
    private static final int READ_BYTES = 1024 * 1024;

    private final Role role;
    private final String channel;
    private final FileLog outbound;
    private final Path inbound;
    private final CursorJournal cursor;
    private final Path directory;

    private FileBridgeChannel(
            Role role,
            String channel,
            FileLog outbound,
            Path inbound,
            CursorJournal cursor,
            Path directory) {
        this.role = role;
        this.channel = channel;
        this.outbound = outbound;
        this.inbound = inbound;
        this.cursor = cursor;
        this.directory = directory;
    }

    public static FileBridgeChannel open(Path root, String channel, Role role) throws IOException {
        validateChannel(channel);
        Path sessions = privateDirectory(requirePrivate(root).resolve("sessions"));
        Path directory = privateDirectory(sessions.resolve(channel));
        Path hostToSandbox = directory.resolve("host-to-sandbox");
        Path sandboxToHost = directory.resolve("sandbox-to-host");
        boolean host = role == Role.HOST;
        FileLog outbound = FileLog.open(host ? hostToSandbox : sandboxToHost, SEGMENT_BYTES, true);
        try {
            var cursor =
                    CursorJournal.open(
                            directory.resolve("cursors").resolve(role.name() + ".cursor.log"));
            return new FileBridgeChannel(
                    role,
                    channel,
                    outbound,
                    host ? sandboxToHost : hostToSandbox,
                    cursor,
                    directory);
        } catch (IOException | RuntimeException exception) {
            outbound.close();
            throw exception;
        }
    }

    private static Path requirePrivate(Path directory) throws IOException {
        var attributes =
                Files.getFileAttributeView(
                        directory, PosixFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
        var ownerOnly = PosixFilePermissions.fromString("rwx------");
        if (attributes == null) {
            Files.createDirectories(directory);
        } else {
            Files.createDirectories(directory, PosixFilePermissions.asFileAttribute(ownerOnly));
            if (!ownerOnly.containsAll(attributes.readAttributes().permissions())) {
                throw new IOException("bridge directory must be private (chmod 700): " + directory);
            }
        }
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("bridge path must be a directory, not a symlink: " + directory);
        }
        return directory;
    }

    private static Path privateDirectory(Path directory) throws IOException {
        var attributes =
                Files.getFileAttributeView(
                        directory, PosixFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
        var ownerOnly = PosixFilePermissions.fromString("rwx------");
        if (attributes == null) {
            Files.createDirectories(directory);
        } else {
            Files.createDirectories(directory, PosixFilePermissions.asFileAttribute(ownerOnly));
            Files.setPosixFilePermissions(directory, ownerOnly);
            if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)
                    || !ownerOnly.containsAll(attributes.readAttributes().permissions())) {
                throw new IOException("bridge directory must be private (chmod 700): " + directory);
            }
        }
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("bridge path must be a directory, not a symlink: " + directory);
        }
        return directory;
    }

    public String channel() {
        return channel;
    }

    public Role role() {
        return role;
    }

    public long send(BridgeEnvelope envelope) throws IOException {
        if (!channel.equals(envelope.channel())) {
            throw new IllegalArgumentException("envelope channel does not match this bridge");
        }
        return outbound.append(BridgeCodec.encode(envelope));
    }

    /** Reads a batch without advancing its cursor; call {@link #commit(Batch)} after handling. */
    public Batch receive() throws IOException {
        return readFrom(cursorPosition());
    }

    LogPosition cursorPosition() {
        return cursor.read().orElse(null);
    }

    Path shimBinding() {
        return directory.resolve("cursors").resolve("sandbox-session.json");
    }

    Batch readFrom(LogPosition from) throws IOException {
        ReadBatch read = FileLog.read(inbound, from, READ_RECORDS, READ_BYTES);
        List<Delivery> deliveries = new ArrayList<>(read.records().size());
        for (LogRecord record : read.records()) {
            deliveries.add(decode(record));
        }
        return new Batch(deliveries);
    }

    private Delivery decode(LogRecord record) {
        BridgeEnvelope envelope;
        boolean invalid = false;
        try {
            envelope = BridgeCodec.decode(record.payload());
            if (envelope == null || !channel.equals(envelope.channel())) {
                throw new IllegalArgumentException("envelope channel does not match this bridge");
            }
        } catch (JacksonException | IllegalArgumentException exception) {
            Throwable cause = exception.getCause();
            String reason =
                    cause instanceof IllegalArgumentException
                            ? cause.getMessage()
                            : exception instanceof IllegalArgumentException
                                    ? exception.getMessage()
                                    : "invalid bridge JSON or envelope";
            LOGGER.warn(
                    "Discarding invalid bridge frame {} on {} ({}): {}",
                    record.seq(),
                    channel,
                    role,
                    reason);
            envelope =
                    BridgeEnvelope.event(
                            "invalid-" + record.seq(),
                            "bridge.error",
                            channel,
                            null,
                            null,
                            JsonNodeFactory.instance
                                    .objectNode()
                                    .put("message", reason)
                                    .put("frameSeq", record.seq()));
            invalid = true;
        }
        return new Delivery(envelope, record.seq(), record.timestamp(), record.next(), invalid);
    }

    public void commit(Batch batch) throws IOException {
        if (!batch.deliveries().isEmpty()) {
            commit(batch.deliveries().getLast());
        }
    }

    void commit(Delivery delivery) throws IOException {
        cursor.append(delivery.next());
    }

    public record Delivery(
            BridgeEnvelope envelope, long seq, long timestamp, LogPosition next, boolean invalid) {}

    public record Batch(List<Delivery> deliveries) {
        public Batch {
            deliveries = List.copyOf(deliveries);
        }

        public List<BridgeEnvelope> envelopes() {
            return deliveries.stream().map(Delivery::envelope).toList();
        }
    }

    private static void validateChannel(String channel) {
        if (channel == null
                || channel.isBlank()
                || !channel.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,127}")) {
            throw new IllegalArgumentException("invalid channel id");
        }
    }

    @Override
    public void close() throws IOException {
        IOException failure = null;
        for (AutoCloseable closeable : List.of(outbound, cursor)) {
            try {
                closeable.close();
            } catch (Exception exception) {
                IOException mapped =
                        exception instanceof IOException io
                                ? io
                                : new IOException(exception.getMessage(), exception);
                if (failure == null) {
                    failure = mapped;
                } else {
                    failure.addSuppressed(mapped);
                }
            }
        }
        if (failure != null) {
            throw failure;
        }
    }
}
