package io.github.devpulse.server.config;

import java.util.Locale;
import java.util.Set;

/** Logging level selected at startup. */
public record LogConfig(String level) {
    private static final Set<String> LEVELS = Set.of("trace", "debug", "info", "warn", "error");

    public LogConfig {
        if (level == null || !LEVELS.contains(level.toLowerCase(Locale.ROOT))) {
            throw new IllegalArgumentException(
                    "log.level must be trace, debug, info, warn or error, not " + level);
        }
        level = level.toLowerCase(Locale.ROOT);
    }

    public static LogConfig defaults() {
        return new LogConfig("info");
    }
}
