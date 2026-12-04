package io.github.devpulse.server.config;

import com.typesafe.config.Config;
import com.typesafe.config.ConfigException;
import com.typesafe.config.ConfigFactory;
import com.typesafe.config.ConfigParseOptions;
import com.typesafe.config.ConfigResolveOptions;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The application configuration: one HOCON file, command-line overrides, built-in defaults.
 *
 * <p>There is deliberately no directory scanning and no workspace/user layering. A missing file
 * means defaults; a malformed file is an error rather than a silent fallback, because a typo in a
 * port should never start the server somewhere unexpected.
 *
 * <p>Every resolved value records where it came from, so {@code doctor} can explain the outcome
 * instead of leaving the user to guess which layer won.
 */
public record AppConfig(
        String host,
        int port,
        Path runDirectory,
        String logLevel,
        Path database,
        Path runs,
        Path bash,
        int maxJobs,
        Path file,
        Map<String, String> sources) {

    public static final List<String> KEYS =
            List.of(
                    "server.host",
                    "server.port",
                    "run.directory",
                    "run.bash",
                    "run.max-jobs",
                    "log.level",
                    "storage.database",
                    "storage.runs");

    /** The path used when {@code --config} is not given. */
    public static Path defaultFile() {
        return Path.of(System.getProperty("user.home"), ".devpulse", "config.conf");
    }

    private static final String DEFAULTS =
            """
            devpulse {
              server { host = "127.0.0.1", port = 12580 }
              run { directory = ".", max-jobs = %d }
              log { level = "info" }
            }
            """
                    .formatted(ServerSettings.DEFAULT_JOBS);

    /**
     * Loads the configuration.
     *
     * @param file the configuration file, or {@code null} to use {@link #defaultFile()}
     * @param portOverride a port from the command line, or {@code null}
     * @param directoryOverride a run directory from the command line, or {@code null}
     */
    public static AppConfig load(Path file, Integer portOverride, Path directoryOverride) {
        var path = (file == null ? defaultFile() : file).toAbsolutePath().normalize();
        var missing = Files.notExists(path, LinkOption.NOFOLLOW_LINKS);
        if (!missing && !Files.isRegularFile(path)) {
            throw new IllegalArgumentException("Configuration is not a regular file: " + path);
        }
        try {
            var persisted =
                    missing
                            ? ConfigFactory.empty()
                            : ConfigFactory.parseFile(
                                    path.toFile(),
                                    ConfigParseOptions.defaults().setAllowMissing(false));
            return resolve(path, persisted, portOverride, directoryOverride);
        } catch (ConfigException exception) {
            throw new IllegalArgumentException(
                    "cannot read configuration " + path + ": " + exception.getMessage(), exception);
        }
    }

    /** Validate a proposed edit using the same rules as startup, without writing it. */
    public static void validate(Path path, Config persisted) {
        resolve(path, persisted, null, null);
    }

    private static AppConfig resolve(
            Path path, Config persisted, Integer portOverride, Path directoryOverride) {
        var sources = new LinkedHashMap<String, String>();
        var config =
                persisted
                        .withFallback(ConfigFactory.parseString(DEFAULTS))
                        .resolve(ConfigResolveOptions.defaults());
        for (var key : KEYS) {
            sources.put(
                    key, persisted.hasPathOrNull("devpulse." + key) ? path.toString() : "default");
        }

        var host = config.getString("devpulse.server.host");
        var port = portOverride == null ? config.getInt("devpulse.server.port") : portOverride;
        if (portOverride != null) {
            sources.put("server.port", "command line");
        }
        var directory =
                directoryOverride == null
                        ? Path.of(config.getString("devpulse.run.directory"))
                        : directoryOverride;
        if (directoryOverride != null) {
            sources.put("run.directory", "command line");
        }

        if (!"127.0.0.1".equals(host) && !"localhost".equals(host)) {
            throw new IllegalArgumentException(
                    "devpulse.server.host must be a loopback address, not " + host);
        }
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException(
                    "devpulse.server.port must be between 1 and 65535, not " + port);
        }
        var level = config.getString("devpulse.log.level").toLowerCase(java.util.Locale.ROOT);
        if (!java.util.Set.of("trace", "debug", "info", "warn", "error").contains(level)) {
            throw new IllegalArgumentException(
                    "devpulse.log.level must be trace, debug, info, warn or error, not " + level);
        }
        var maxJobs = config.getNumber("devpulse.run.max-jobs").doubleValue();
        if (maxJobs < 1 || maxJobs > Integer.MAX_VALUE || maxJobs != Math.rint(maxJobs)) {
            throw new IllegalArgumentException("devpulse.run.max-jobs must be a positive integer");
        }
        var database =
                absolutePath(
                        config,
                        "storage.database",
                        ServerPaths.defaults().home().resolve("server-data"));
        if (database.getFileName() == null) {
            throw new IllegalArgumentException(
                    "devpulse.storage.database must name a database file");
        }

        return new AppConfig(
                host,
                port,
                directory,
                level,
                database,
                absolutePath(config, "storage.runs", ServerPaths.defaults().home().resolve("runs")),
                absolutePath(config, "run.bash", null),
                (int) maxJobs,
                path,
                Map.copyOf(sources));
    }

    private static Path absolutePath(Config config, String name, Path fallback) {
        var key = "devpulse." + name;
        if (!config.hasPathOrNull(key) || (fallback == null && config.getIsNull(key))) {
            return fallback == null ? null : fallback.toAbsolutePath().normalize();
        }
        var value = config.getString(key);
        if (fallback == null && "auto".equals(value)) {
            return null;
        }
        var path = Path.of(value);
        if (value.isBlank() || !path.isAbsolute()) {
            throw new IllegalArgumentException(key + " must be an absolute path");
        }
        return path.normalize();
    }

    /** The configuration file used, for messages. */
    public static String describe(Path file) {
        var path = file == null ? defaultFile() : file;
        return Files.isRegularFile(path) ? path.toString() : path + " (missing, using defaults)";
    }

    public Map<String, String> values() {
        var values = new LinkedHashMap<String, String>();
        values.put("server.host", host);
        values.put("server.port", Integer.toString(port));
        values.put("run.directory", runDirectory.toString());
        values.put("run.bash", bash == null ? "auto" : bash.toString());
        values.put("run.max-jobs", Integer.toString(maxJobs));
        values.put("log.level", logLevel);
        values.put("storage.database", database.toString());
        values.put("storage.runs", runs.toString());
        return values;
    }
}
