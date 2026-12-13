package io.github.devpulse.opencode.bridge;

import static io.github.devpulse.opencode.bridge.BridgeCodec.MAPPER;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import tools.jackson.core.JacksonException;

/** Persistent result of a channel's session.create command. */
record ShimBinding(String commandId, String sessionId, String title, String directory) {
    ShimBinding {
        if (commandId == null || commandId.isBlank() || sessionId == null || sessionId.isBlank()) {
            throw new IllegalArgumentException("invalid sandbox session binding");
        }
    }

    static ShimBinding load(Path file) throws IOException {
        try {
            var binding = MAPPER.readValue(Files.readAllBytes(file), ShimBinding.class);
            if (binding == null) {
                throw new IOException("empty sandbox session binding");
            }
            return binding;
        } catch (NoSuchFileException absent) {
            return null;
        } catch (JacksonException invalid) {
            throw new IOException("invalid sandbox session binding", invalid);
        }
    }

    void save(Path file) throws IOException {
        Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
        try {
            try (var output =
                    FileChannel.open(
                            temporary,
                            StandardOpenOption.CREATE,
                            StandardOpenOption.TRUNCATE_EXISTING,
                            StandardOpenOption.WRITE)) {
                var bytes = ByteBuffer.wrap(MAPPER.writeValueAsBytes(this));
                while (bytes.hasRemaining()) {
                    output.write(bytes);
                }
                output.force(true);
            }
            Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
