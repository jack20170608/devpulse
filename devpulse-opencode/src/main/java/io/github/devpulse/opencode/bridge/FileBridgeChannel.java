package io.github.devpulse.opencode.bridge;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * One bidirectional host/sandbox channel. Each direction has exactly one writer and one reader; the
 * two directions never share a log or a cursor file.
 */
public final class FileBridgeChannel implements AutoCloseable {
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
    private final FileLog inbound;
    private final CursorJournal cursor;

    private FileBridgeChannel(
            Role role, String channel, FileLog outbound, FileLog inbound, CursorJournal cursor) {
        this.role = role;
        this.channel = channel;
        this.outbound = outbound;
        this.inbound = inbound;
        this.cursor = cursor;
    }

    public static FileBridgeChannel open(Path root, String channel, Role role) throws IOException {
        validateChannel(channel);
        Path directory = root.resolve("sessions").resolve(channel);
        Files.createDirectories(directory);
        FileLog hostToSandbox =
                FileLog.open(directory.resolve("host-to-sandbox"), SEGMENT_BYTES, true);
        FileLog sandboxToHost =
                FileLog.open(directory.resolve("sandbox-to-host"), SEGMENT_BYTES, true);
        CursorJournal cursor =
                CursorJournal.open(
                        directory.resolve("cursors").resolve(role.name() + ".cursor.log"));
        return switch (role) {
            case HOST -> new FileBridgeChannel(role, channel, hostToSandbox, sandboxToHost, cursor);
            case SANDBOX ->
                    new FileBridgeChannel(role, channel, sandboxToHost, hostToSandbox, cursor);
        };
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
        LogPosition from = cursor.read().orElse(null);
        ReadBatch read = inbound.read(from, READ_RECORDS, READ_BYTES);
        if (read.records().isEmpty()) {
            return new Batch(List.of(), null);
        }
        List<BridgeEnvelope> envelopes = new ArrayList<>(read.records().size());
        for (LogRecord record : read.records()) {
            envelopes.add(BridgeCodec.decode(record.payload()));
        }
        return new Batch(envelopes, read.next());
    }

    public void commit(Batch batch) throws IOException {
        if (batch.next() != null) {
            cursor.append(batch.next());
        }
    }

    public record Batch(List<BridgeEnvelope> envelopes, LogPosition next) {}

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
        for (AutoCloseable closeable : List.of(outbound, inbound, cursor)) {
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
