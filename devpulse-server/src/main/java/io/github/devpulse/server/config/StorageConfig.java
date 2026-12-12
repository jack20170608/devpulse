package io.github.devpulse.server.config;

import java.nio.file.Path;

/** Server-owned database and run storage paths. */
public record StorageConfig(Path database, Path runs) {
    public StorageConfig {
        if (database == null || runs == null) {
            throw new IllegalArgumentException("storage paths must not be null");
        }
    }

    public static StorageConfig defaults() {
        var paths = ServerPaths.defaults();
        return new StorageConfig(paths.home().resolve("server-data"), paths.home().resolve("runs"));
    }
}
