package io.github.devpulse.opencode.bridge;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Optional;
import java.util.zip.CRC32C;

/**
 * Append-only cursor journal. Only the consuming process writes it, so no lock is needed. A torn
 * final entry is ignored and the previous entry wins.
 */
public final class CursorJournal implements AutoCloseable {
    private static final int MAGIC = 0x4442434A; // DBCJ
    private static final int BYTES = 32;
    private final FileChannel channel;
    private LogPosition latest;

    private CursorJournal(FileChannel channel, LogPosition latest) {
        this.channel = channel;
        this.latest = latest;
    }

    public static CursorJournal open(Path file) throws IOException {
        Path parent = file.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        FileChannel channel =
                FileChannel.open(
                        file,
                        StandardOpenOption.CREATE,
                        StandardOpenOption.READ,
                        StandardOpenOption.WRITE);
        try {
            Scan scan = scan(channel);
            channel.truncate(scan.validEnd());
            channel.position(scan.validEnd());
            return new CursorJournal(channel, scan.latest());
        } catch (IOException | RuntimeException exception) {
            channel.close();
            throw exception;
        }
    }

    public synchronized void append(LogPosition position) throws IOException {
        if (latest != null && position.nextSeq() <= latest.nextSeq()) {
            return;
        }
        ByteBuffer buffer = ByteBuffer.allocate(BYTES);
        buffer.putInt(MAGIC);
        buffer.putLong(position.segmentBase());
        buffer.putLong(position.offset());
        buffer.putLong(position.nextSeq());
        buffer.putInt(crc(position));
        buffer.flip();
        long start = channel.position();
        try {
            while (buffer.hasRemaining()) {
                channel.write(buffer);
            }
            channel.force(false);
        } catch (IOException exception) {
            try {
                channel.truncate(start);
                channel.position(start);
            } catch (IOException rollback) {
                exception.addSuppressed(rollback);
            }
            throw exception;
        }
        latest = position;
    }

    public synchronized Optional<LogPosition> read() {
        return Optional.ofNullable(latest);
    }

    private static Scan scan(FileChannel channel) throws IOException {
        long size = channel.size();
        LogPosition latest = null;
        long validEnd = 0;
        for (long at = 0; at + BYTES <= size; at += BYTES) {
            ByteBuffer buffer = ByteBuffer.allocate(BYTES);
            while (buffer.hasRemaining()) {
                int read = channel.read(buffer, at + buffer.position());
                if (read < 0) {
                    return new Scan(latest, validEnd);
                }
            }
            buffer.flip();
            if (buffer.getInt() != MAGIC) {
                break;
            }
            LogPosition candidate =
                    new LogPosition(buffer.getLong(), buffer.getLong(), buffer.getLong());
            int expected = buffer.getInt();
            if (crc(candidate) != expected) {
                break;
            }
            latest = candidate;
            validEnd = at + BYTES;
        }
        return new Scan(latest, validEnd);
    }

    private static int crc(LogPosition position) {
        CRC32C crc = new CRC32C();
        ByteBuffer buffer = ByteBuffer.allocate(24);
        buffer.putLong(position.segmentBase())
                .putLong(position.offset())
                .putLong(position.nextSeq());
        crc.update(buffer.array());
        return (int) crc.getValue();
    }

    private record Scan(LogPosition latest, long validEnd) {}

    @Override
    public synchronized void close() throws IOException {
        channel.close();
    }
}
