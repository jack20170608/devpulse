package io.github.devpulse.server.config;

import io.github.devpulse.server.opencode.OpencodeConfig;
import java.nio.file.Path;

/**
 * Everything the server needs before it starts.
 *
 * <p>The runtime settings are a composition of the same sub-configurations as {@link AppConfig};
 * the embedded constructors exist for tests that do not load a configuration file.
 *
 * @param web HTTP listener settings
 * @param run workspace execution defaults
 * @param storage database and run storage paths
 * @param opencode optional opencode transport settings
 * @param stateFile where the running server records pid, port and boot id
 * @param config the immutable startup configuration, absent in embedded/test servers
 */
public record ServerSettings(
        WebConfig web,
        RunConfig run,
        StorageConfig storage,
        OpencodeConfig opencode,
        Path stateFile,
        AppConfig config) {

    /** The port a personal local server uses unless told otherwise. */
    public static final int DEFAULT_PORT = 12580;

    public static final int DEFAULT_JOBS = 4;

    public static ServerSettings from(AppConfig config) {
        return new ServerSettings(
                config.web(),
                config.run(),
                config.storage(),
                config.opencode(),
                ServerPaths.defaults().state(),
                config);
    }

    public String host() {
        return web.host();
    }

    public int port() {
        return web.port();
    }

    public Path directory() {
        return run.directory();
    }

    public Path database() {
        return storage.database();
    }

    public Path runs() {
        return storage.runs();
    }

    public Path bash() {
        return run.bash();
    }

    public int maxJobs() {
        return run.maxJobs();
    }

    public ServerSettings {
        if (web == null || run == null || storage == null || opencode == null) {
            throw new IllegalArgumentException(
                    "Server settings need web, run, storage and opencode");
        }
        if (stateFile == null) {
            throw new IllegalArgumentException("Server settings need a state file");
        }
    }

    /** Test-friendly form with the default max jobs and opencode settings. */
    public ServerSettings(
            String host, int port, Path stateFile, Path directory, Path database, Path runs) {
        this(
                new WebConfig(host, port),
                new RunConfig(directory, null, DEFAULT_JOBS),
                new StorageConfig(database, runs),
                OpencodeConfig.defaults(),
                stateFile,
                null);
    }

    public ServerSettings(
            String host,
            int port,
            Path stateFile,
            Path directory,
            Path database,
            Path runs,
            AppConfig config) {
        this(
                new WebConfig(host, port),
                new RunConfig(
                        directory,
                        config == null ? null : config.bash(),
                        config == null ? DEFAULT_JOBS : config.maxJobs()),
                new StorageConfig(database, runs),
                config == null ? OpencodeConfig.defaults() : config.opencode(),
                stateFile,
                config);
    }

    /** A test-friendly form that keeps the database next to the state file. */
    public ServerSettings(String host, int port, Path stateFile, Path directory) {
        this(
                host,
                port,
                stateFile,
                directory,
                stateFile.toAbsolutePath().getParent().resolve("server.mv.db"),
                stateFile.toAbsolutePath().getParent().resolve("runs"));
    }

    public ServerSettings(String host, int port, Path stateFile, Path directory, Path database) {
        this(
                host,
                port,
                stateFile,
                directory,
                database,
                stateFile.toAbsolutePath().getParent().resolve("runs"));
    }
}
