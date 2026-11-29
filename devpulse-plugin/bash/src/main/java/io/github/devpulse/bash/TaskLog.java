package io.github.devpulse.bash;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.Writer;

/**
 * One task's two log streams, kept separate on purpose:
 *
 * <ul>
 *   <li>{@link #transcript()} is the command's raw stdout/stderr, byte-for-byte;
 *   <li>{@link #event} is the framework's lifecycle record, timestamped and leveled.
 * </ul>
 *
 * <p>The transcript must stay diffable and replayable, so it never goes through a log formatter.
 * The event stream is the machine-readable side: started, exit code, daemon readiness, errors.
 */
public interface TaskLog extends AutoCloseable {
    /** The raw command output writer. */
    BufferedWriter transcript();

    /** Append one framework event to this task's event stream. */
    void event(String level, String message) throws IOException;

    @Override
    void close() throws IOException;

    /** A sink for callers that run tasks without a history, such as adapter unit tests. */
    static TaskLog discard() {
        return new TaskLog() {
            private final BufferedWriter transcript = new BufferedWriter(Writer.nullWriter());

            @Override
            public BufferedWriter transcript() {
                return transcript;
            }

            @Override
            public void event(String level, String message) {
                // No history: events have nowhere to go.
            }

            @Override
            public void close() throws IOException {
                transcript.close();
            }
        };
    }
}
