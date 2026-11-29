package io.github.devpulse.server.api;

import io.github.devpulse.server.http.ApiException;
import io.github.devpulse.storage.ProjectRecord;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;

/** Resolves the {@code project} parameter the same way a run derives its project identity. */
final class Projects {
    private Projects() {}

    static ProjectRecord resolve(String directory) {
        if (directory == null || directory.isBlank()) {
            throw new ApiException(400, "USAGE", "project is required.");
        }
        Path path;
        try {
            path = Path.of(directory).toAbsolutePath().normalize();
        } catch (RuntimeException exception) {
            throw new ApiException(400, "USAGE", "Invalid project path: " + directory);
        }
        if (!Files.isDirectory(path)) {
            throw new ApiException(
                    404, "TARGET_INVALID", "Project directory does not exist: " + path);
        }
        var name = path.getFileName() == null ? path.toString() : path.getFileName().toString();
        var id =
                UUID.nameUUIDFromBytes(path.toString().getBytes(StandardCharsets.UTF_8)).toString();
        var now = Instant.now();
        return new ProjectRecord(id, path.toString(), name, now, now);
    }
}
