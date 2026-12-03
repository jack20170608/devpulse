package io.github.devpulse.bash;

import io.github.devpulse.storage.RunStore;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

final class RecordingHistory implements TaskHistory {
    private final Path directory;

    RecordingHistory(Path directory) {
        this.directory = directory;
    }

    @Override
    public String id() {
        return "run";
    }

    @Override
    public Path directory() {
        return directory;
    }

    @Override
    public String taskId(String name) {
        return name;
    }

    @Override
    public RunStore store() {
        throw new UnsupportedOperationException("No store in this test history.");
    }

    @Override
    public void started(String name) {}

    @Override
    public TaskLog openLog(String name, boolean append) throws IOException {
        var raw =
                Files.newBufferedWriter(
                        directory.resolve(name + ".log"),
                        StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE,
                        StandardOpenOption.TRUNCATE_EXISTING);
        var events =
                Files.newBufferedWriter(
                        directory.resolve(name + ".events.log"),
                        StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE,
                        StandardOpenOption.TRUNCATE_EXISTING);
        return new TaskLog() {
            @Override
            public BufferedWriter transcript() {
                return raw;
            }

            @Override
            public void event(String level, String message) throws IOException {
                events.write(level + " " + message + "\n");
                events.flush();
            }

            @Override
            public void close() throws IOException {
                raw.close();
                events.close();
            }
        };
    }

    @Override
    public void processExited(String name, int exitCode) {}
}
