package io.github.devpulse.server.state;

import io.github.devpulse.server.json.Json;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.Optional;

/**
 * What a client needs to reach a running server, written when the server starts.
 *
 * <p>The JSON is written and read field by field rather than through a reflective mapper: Gson's
 * record support needs reflection at runtime, which the native image does not provide without extra
 * registration.
 */
public record ServerState(long pid, int port, String bootId, String version, Instant startedAt) {

    public void write(Path file) throws IOException {
        var json =
                "{\"pid\":"
                        + pid
                        + ",\"port\":"
                        + port
                        + ",\"bootId\":"
                        + quote(bootId)
                        + ",\"version\":"
                        + quote(version)
                        + ",\"startedAt\":"
                        + quote(startedAt.toString())
                        + "}";
        Files.createDirectories(file.toAbsolutePath().getParent());
        update(file, () -> Files.writeString(file, json, StandardCharsets.UTF_8));
    }

    /** The recorded state, or empty when no server ever wrote one. */
    public static Optional<ServerState> read(Path file) {
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        try {
            var root = Json.parse(Files.readString(file, StandardCharsets.UTF_8));
            return Optional.of(
                    new ServerState(
                            root.get("pid").asLong(),
                            root.get("port").asInt(),
                            root.get("bootId").asText(),
                            root.get("version").asText(),
                            Instant.parse(root.get("startedAt").asText())));
        } catch (IOException | RuntimeException exception) {
            return Optional.empty();
        }
    }

    public static void clear(Path file, String bootId) throws IOException {
        if (Files.notExists(file)) {
            return;
        }
        update(
                file,
                () -> {
                    if (read(file).filter(state -> state.bootId().equals(bootId)).isPresent()) {
                        Files.deleteIfExists(file);
                    }
                });
    }

    private static synchronized void update(Path file, StateUpdate action) throws IOException {
        var lockFile = file.resolveSibling(file.getFileName() + ".lock");
        try (var channel =
                        FileChannel.open(
                                lockFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                var lock = channel.lock()) {
            action.run();
        }
    }

    @FunctionalInterface
    private interface StateUpdate {
        void run() throws IOException;
    }

    private static String quote(String value) {
        var escaped = value.replace("\\", "\\\\").replace("\"", "\\\"");
        return "\"" + escaped + "\"";
    }
}
