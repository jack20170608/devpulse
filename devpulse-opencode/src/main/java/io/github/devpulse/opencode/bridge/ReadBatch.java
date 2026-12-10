package io.github.devpulse.opencode.bridge;

import java.util.List;

/** Records read from a cursor plus the position to resume from. */
public record ReadBatch(List<LogRecord> records, LogPosition next) {
    public ReadBatch {
        records = List.copyOf(records);
    }
}
