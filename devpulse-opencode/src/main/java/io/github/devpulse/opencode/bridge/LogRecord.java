package io.github.devpulse.opencode.bridge;

/** One complete record decoded from an append-only segment. */
public record LogRecord(long seq, long timestamp, byte[] payload, LogPosition next) {
    public LogRecord {
        if (payload == null) {
            throw new IllegalArgumentException("payload must not be null");
        }
    }
}
