package io.github.devpulse.opencode.bridge;

/** A byte position in one append-only segment. */
public record LogPosition(long segmentBase, long offset, long nextSeq) {
    public LogPosition {
        if (segmentBase < 0 || offset < 0 || nextSeq < 0) {
            throw new IllegalArgumentException("position values must be non-negative");
        }
    }

    public static LogPosition start(long segmentBase) {
        return new LogPosition(segmentBase, 0, segmentBase);
    }
}
