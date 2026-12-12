package io.github.devpulse.server.config;

import java.nio.file.Path;

/** Workspace execution defaults. */
public record RunConfig(Path directory, Path bash, int maxJobs) {
    public static final int DEFAULT_MAX_JOBS = 4;

    public RunConfig {
        if (directory == null) {
            throw new IllegalArgumentException("run.directory must not be null");
        }
        if (maxJobs < 1) {
            throw new IllegalArgumentException("run.max-jobs must be positive");
        }
    }

    public static RunConfig defaults() {
        return new RunConfig(Path.of("."), null, DEFAULT_MAX_JOBS);
    }
}
