package io.github.devpulse.opencode.bridge;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FileLogTest {
    @Test
    void appendsAndReadsFromACursor(@TempDir Path directory) throws Exception {
        try (FileLog log = FileLog.open(directory, 1024, true)) {
            assertThat(log.append(bytes("a"))).isZero();
            assertThat(log.append(bytes("bb"))).isEqualTo(1);
            assertThat(log.append(bytes("ccc"))).isEqualTo(2);

            ReadBatch batch = log.read(null, 10, 1024);
            assertThat(batch.records()).extracting(LogRecord::seq).containsExactly(0L, 1L, 2L);
            assertThat(batch.records())
                    .extracting(record -> new String(record.payload(), StandardCharsets.UTF_8))
                    .containsExactly("a", "bb", "ccc");
            assertThat(batch.next().nextSeq()).isEqualTo(3);

            ReadBatch empty = log.read(batch.next(), 10, 1024);
            assertThat(empty.records()).isEmpty();
            assertThat(empty.next()).isEqualTo(batch.next());
        }
    }

    @Test
    void recoversFromAPartialTail(@TempDir Path directory) throws Exception {
        try (FileLog log = FileLog.open(directory, 1024, true)) {
            log.append(bytes("one"));
            log.append(bytes("two"));
        }
        Path segment = directory.resolve(String.format("%020d.log", 0));
        long size = Files.size(segment);
        Files.write(segment, new byte[] {1, 2, 3}, StandardOpenOption.APPEND);

        try (FileLog log = FileLog.open(directory, 1024, true)) {
            assertThat(log.append(bytes("three"))).isEqualTo(2);
            ReadBatch batch = log.read(null, 10, 1024);
            assertThat(batch.records())
                    .extracting(record -> new String(record.payload(), StandardCharsets.UTF_8))
                    .containsExactly("one", "two", "three");
        }
        assertThat(Files.size(segment)).isGreaterThan(size);
    }

    @Test
    void rollsAndReadsAcrossSegments(@TempDir Path directory) throws Exception {
        try (FileLog log = FileLog.open(directory, 29, true)) {
            log.append(bytes("a"));
            log.append(bytes("b"));
            log.append(bytes("c"));
            ReadBatch batch = log.read(null, 10, 1024);
            assertThat(batch.records())
                    .extracting(record -> new String(record.payload(), StandardCharsets.UTF_8))
                    .containsExactly("a", "b", "c");
            assertThat(batch.records()).extracting(LogRecord::seq).containsExactly(0L, 1L, 2L);
        }
        try (var files = Files.list(directory)) {
            assertThat(files.filter(path -> path.toString().endsWith(".log")).count()).isEqualTo(3);
        }
    }

    @Test
    void cursorJournalKeepsTheLastCompleteEntry(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("cursor.log");
        try (CursorJournal journal = CursorJournal.open(file)) {
            journal.append(new LogPosition(0, 10, 1));
            journal.append(new LogPosition(2, 20, 3));
            assertThat(journal.read()).contains(new LogPosition(2, 20, 3));
        }
        Files.write(file, new byte[] {9, 9, 9}, StandardOpenOption.APPEND);
        try (CursorJournal journal = CursorJournal.open(file)) {
            assertThat(journal.read()).contains(new LogPosition(2, 20, 3));
            journal.append(new LogPosition(2, 30, 4));
            assertThat(journal.read()).contains(new LogPosition(2, 30, 4));
        }
    }

    @Test
    void reportedPositionMatchesReaderCursor(@TempDir Path directory) throws Exception {
        try (FileLog log = FileLog.open(directory, 1024, false)) {
            log.append(bytes("x"));
            LogPosition position = log.position();
            ReadBatch batch = log.read(position, 10, 1024);
            assertThat(batch.records()).isEmpty();
            assertThat(batch.next()).isEqualTo(position);
        }
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void cursorJournalReturnsEmptyForNewFile(@TempDir Path directory) throws Exception {
        try (CursorJournal journal = CursorJournal.open(directory.resolve("cursor.log"))) {
            assertThat(journal.read()).isEmpty();
        }
    }
}
