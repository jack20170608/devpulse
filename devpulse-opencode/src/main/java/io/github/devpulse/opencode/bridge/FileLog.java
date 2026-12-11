package io.github.devpulse.opencode.bridge;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.zip.CRC32C;

/**
 * Single-writer append-only segment log. Readers never lock; they seek from a persisted {@link
 * LogPosition} and stop at the first incomplete or invalid frame.
 */
public final class FileLog implements AutoCloseable {
    public static final int MAGIC = 0x44425231; // DBR1
    public static final int HEADER_BYTES = 28;
    private static final int MAX_PAYLOAD = 8 * 1024 * 1024;
    private static final String SUFFIX = ".log";

    private final Path directory;
    private final long segmentBytes;
    private final boolean syncEachAppend;
    private FileChannel writer;
    private long segmentBase;
    private long position;
    private long nextSeq;

    private FileLog(Path directory, long segmentBytes, boolean syncEachAppend) {
        this.directory = directory;
        this.segmentBytes = segmentBytes;
        this.syncEachAppend = syncEachAppend;
    }

    public static FileLog open(Path directory, long segmentBytes, boolean syncEachAppend)
            throws IOException {
        if (segmentBytes < HEADER_BYTES + 1) {
            throw new IllegalArgumentException("segmentBytes is too small");
        }
        Files.createDirectories(directory);
        var log = new FileLog(directory, segmentBytes, syncEachAppend);
        log.recover();
        return log;
    }

    private void recover() throws IOException {
        List<Segment> segments = segments(directory);
        if (segments.isEmpty()) {
            segmentBase = 0;
            nextSeq = 0;
            position = 0;
            writer = openSegment(segmentBase);
            return;
        }
        Segment last = segments.getLast();
        Scan scan = scan(last.path());
        writer = FileChannel.open(last.path(), StandardOpenOption.WRITE);
        writer.truncate(scan.validEnd);
        writer.position(scan.validEnd);
        segmentBase = last.base();
        position = scan.validEnd;
        nextSeq = scan.lastSeq + 1;
    }

    public synchronized long append(byte[] payload) throws IOException {
        if (writer == null) {
            throw new IOException("bridge log is closed");
        }
        if (payload == null) {
            throw new IllegalArgumentException("payload must not be null");
        }
        if (payload.length > MAX_PAYLOAD) {
            throw new IllegalArgumentException("payload exceeds " + MAX_PAYLOAD + " bytes");
        }
        if (position > 0 && position >= segmentBytes) {
            roll();
        }
        long seq = nextSeq;
        long timestamp = System.currentTimeMillis();
        ByteBuffer header = header(seq, timestamp, payload);
        long start = position;
        writer.position(start);
        writeFully(header, ByteBuffer.wrap(payload), writer);
        position = start + HEADER_BYTES + payload.length;
        nextSeq++;
        if (syncEachAppend) {
            writer.force(false);
        }
        return seq;
    }

    public synchronized LogPosition position() {
        return new LogPosition(segmentBase, position, nextSeq);
    }

    public synchronized void force() throws IOException {
        writer.force(false);
    }

    public ReadBatch read(LogPosition from, int maxRecords, int maxBytes) throws IOException {
        return read(directory, from, maxRecords, maxBytes);
    }

    static ReadBatch read(Path directory, LogPosition from, int maxRecords, int maxBytes)
            throws IOException {
        if (maxRecords <= 0 || maxBytes <= 0) {
            throw new IllegalArgumentException("limits must be positive");
        }
        List<Segment> segments = segments(directory);
        if (segments.isEmpty()) {
            return new ReadBatch(List.of(), new LogPosition(0, 0, 0));
        }
        LogPosition cursor = from == null ? LogPosition.start(segments.getFirst().base()) : from;
        int index = segmentIndex(segments, cursor.segmentBase());
        if (index < 0) {
            index = firstAtOrAfter(segments, cursor.segmentBase());
            if (index < 0) {
                return new ReadBatch(List.of(), cursor);
            }
            cursor = LogPosition.start(segments.get(index).base());
        }
        List<LogRecord> records = new ArrayList<>();
        while (index < segments.size()) {
            Segment segment = segments.get(index);
            long offset = segment.base() == cursor.segmentBase() ? cursor.offset() : 0;
            long expected =
                    segment.base() == cursor.segmentBase() ? cursor.nextSeq() : segment.base();
            int bytes = records.stream().mapToInt(record -> record.payload().length).sum();
            SegmentRead result =
                    readSegment(segment, offset, expected, records, bytes, maxRecords, maxBytes);
            cursor = result.next();
            if (!result.complete() || records.size() >= maxRecords) {
                return new ReadBatch(records, cursor);
            }
            index++;
            if (index < segments.size()) {
                cursor = LogPosition.start(segments.get(index).base());
            }
        }
        return new ReadBatch(records, cursor);
    }

    /** Returns the resume position and whether the segment was fully consumed. */
    private static SegmentRead readSegment(
            Segment segment,
            long offset,
            long expected,
            List<LogRecord> records,
            int bytesSoFar,
            int maxRecords,
            int maxBytes)
            throws IOException {
        try (FileChannel channel = FileChannel.open(segment.path(), StandardOpenOption.READ)) {
            long size = channel.size();
            long at = offset;
            long seq = expected;
            int bytes = bytesSoFar;
            while (records.size() < maxRecords) {
                if (at == size) {
                    return new SegmentRead(new LogPosition(segment.base(), at, seq), true);
                }
                if (at + HEADER_BYTES > size) {
                    return new SegmentRead(new LogPosition(segment.base(), at, seq), false);
                }
                ByteBuffer header = ByteBuffer.allocate(HEADER_BYTES);
                readFully(channel, header, at);
                header.flip();
                int magic = header.getInt();
                int length = header.getInt();
                long frameSeq = header.getLong();
                long timestamp = header.getLong();
                int expectedCrc = header.getInt();
                if (magic != MAGIC || length < 0 || length > MAX_PAYLOAD || frameSeq != seq) {
                    return new SegmentRead(new LogPosition(segment.base(), at, seq), false);
                }
                if (at + HEADER_BYTES + length > size) {
                    return new SegmentRead(new LogPosition(segment.base(), at, seq), false);
                }
                if (!records.isEmpty() && bytes + length > maxBytes) {
                    return new SegmentRead(new LogPosition(segment.base(), at, seq), false);
                }
                ByteBuffer body = ByteBuffer.allocate(length);
                readFully(channel, body, at + HEADER_BYTES);
                byte[] payload = body.array();
                if (crc(frameSeq, timestamp, payload) != expectedCrc) {
                    return new SegmentRead(new LogPosition(segment.base(), at, seq), false);
                }
                bytes += length;
                at += HEADER_BYTES + length;
                seq++;
                records.add(
                        new LogRecord(
                                frameSeq,
                                timestamp,
                                payload,
                                new LogPosition(segment.base(), at, seq)));
            }
            return new SegmentRead(new LogPosition(segment.base(), at, seq), true);
        }
    }

    private void roll() throws IOException {
        writer.close();
        segmentBase = nextSeq;
        position = 0;
        writer = openSegment(segmentBase);
    }

    private FileChannel openSegment(long base) throws IOException {
        Path path = segmentPath(base);
        return FileChannel.open(
                path, StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.READ);
    }

    private static List<Segment> segments(Path directory) throws IOException {
        if (!Files.isDirectory(directory)) {
            return List.of();
        }
        try (var stream = Files.list(directory)) {
            return stream.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().matches("0[0-9]{19}\\.log"))
                    .map(path -> new Segment(baseOf(path), path))
                    .sorted(Comparator.comparingLong(Segment::base))
                    .toList();
        }
    }

    private Scan scan(Path path) throws IOException {
        try (FileChannel channel = FileChannel.open(path, StandardOpenOption.READ)) {
            long size = channel.size();
            long at = 0;
            long lastSeq = baseOf(path) - 1;
            while (at + HEADER_BYTES <= size) {
                ByteBuffer header = ByteBuffer.allocate(HEADER_BYTES);
                readFully(channel, header, at);
                header.flip();
                int magic = header.getInt();
                int length = header.getInt();
                long seq = header.getLong();
                long timestamp = header.getLong();
                int crc = header.getInt();
                if (magic != MAGIC || length < 0 || length > MAX_PAYLOAD) {
                    break;
                }
                if (at + HEADER_BYTES + length > size) {
                    break;
                }
                ByteBuffer body = ByteBuffer.allocate(length);
                readFully(channel, body, at + HEADER_BYTES);
                if (crc(seq, timestamp, body.array()) != crc) {
                    break;
                }
                lastSeq = seq;
                at += HEADER_BYTES + length;
            }
            return new Scan(at, lastSeq);
        }
    }

    private static int segmentIndex(List<Segment> segments, long base) {
        for (int i = 0; i < segments.size(); i++) {
            if (segments.get(i).base() == base) {
                return i;
            }
        }
        return -1;
    }

    private static int firstAtOrAfter(List<Segment> segments, long base) {
        for (int i = 0; i < segments.size(); i++) {
            if (segments.get(i).base() >= base) {
                return i;
            }
        }
        return -1;
    }

    private Path segmentPath(long base) {
        return directory.resolve(String.format(Locale.ROOT, "%020d%s", base, SUFFIX));
    }

    private static long baseOf(Path path) {
        String name = path.getFileName().toString();
        return Long.parseLong(name.substring(0, name.length() - SUFFIX.length()));
    }

    private static ByteBuffer header(long seq, long timestamp, byte[] payload) {
        ByteBuffer header = ByteBuffer.allocate(HEADER_BYTES);
        header.putInt(MAGIC);
        header.putInt(payload.length);
        header.putLong(seq);
        header.putLong(timestamp);
        header.putInt(crc(seq, timestamp, payload));
        header.flip();
        return header;
    }

    private static int crc(long seq, long timestamp, byte[] payload) {
        CRC32C crc = new CRC32C();
        ByteBuffer meta = ByteBuffer.allocate(16);
        meta.putLong(seq).putLong(timestamp);
        crc.update(meta.array());
        crc.update(payload);
        return (int) crc.getValue();
    }

    private void writeFully(ByteBuffer header, ByteBuffer body, FileChannel target)
            throws IOException {
        while (header.hasRemaining() || body.hasRemaining()) {
            target.write(new ByteBuffer[] {header, body});
        }
    }

    private static void readFully(FileChannel channel, ByteBuffer target, long at)
            throws IOException {
        while (target.hasRemaining()) {
            int read = channel.read(target, at + target.position());
            if (read < 0) {
                throw new IOException("unexpected end of file");
            }
        }
    }

    @Override
    public synchronized void close() throws IOException {
        if (writer != null) {
            writer.close();
            writer = null;
        }
    }

    private record Segment(long base, Path path) {}

    private record Scan(long validEnd, long lastSeq) {}

    private record SegmentRead(LogPosition next, boolean complete) {}
}
