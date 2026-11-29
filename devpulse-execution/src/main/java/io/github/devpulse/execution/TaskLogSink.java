package io.github.devpulse.execution;

import io.github.devpulse.bash.TaskLog;
import java.io.BufferedWriter;
import java.io.IOException;
import java.time.Instant;

/**
 * A task's two writers, owned for the duration of one attempt.
 *
 * <p>The transcript is written by the output reader thread; events are written by the task thread.
 * They never share a writer, so raw bytes cannot be interleaved with framework lines.
 */
final class TaskLogSink implements TaskLog {
    private final BufferedWriter transcript;
    private final BufferedWriter events;

    TaskLogSink(BufferedWriter transcript, BufferedWriter events) {
        this.transcript = transcript;
        this.events = events;
    }

    @Override
    public BufferedWriter transcript() {
        return transcript;
    }

    @Override
    public synchronized void event(String level, String message) throws IOException {
        events.write(Instant.now() + " " + level + " " + message + "\n");
        events.flush();
    }

    @Override
    public void close() throws IOException {
        try {
            transcript.close();
        } catch (IOException exception) {
            try {
                events.close();
            } catch (IOException close) {
                exception.addSuppressed(close);
            }
            throw exception;
        }
        events.close();
    }
}
