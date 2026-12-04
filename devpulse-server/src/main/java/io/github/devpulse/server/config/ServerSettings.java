package io.github.devpulse.server.config;

import java.nio.file.Path;

/**
 * Everything the server needs before it starts.
 *
 * @param host the interface to bind; loopback only
 * @param port the port to bind; {@code 12580} by default, and a busy port is an error rather than a
 *     silent fallback so clients always know where to connect. Zero asks the OS for a port and is
 *     used only by tests.
 * @param stateFile where the running server records pid, port and boot id
 * @param directory the workspace directory the doctor report inspects
 * @param database the central workflow database the server owns
 * @param runs the server-owned directory containing run data and logs
 * @param config the immutable startup configuration, absent in embedded/test servers
 */
public record ServerSettings(
        String host,
        int port,
        Path stateFile,
        Path directory,
        Path database,
        Path runs,
        AppConfig config) {

    /** The port a personal local server uses unless told otherwise. */
    public static final int DEFAULT_PORT = 12580;

    public static final int DEFAULT_JOBS = 4;

    public static ServerSettings from(AppConfig config) {
        return new ServerSettings(
                config.host(),
                config.port(),
                ServerPaths.defaults().state(),
                config.runDirectory().toAbsolutePath().normalize(),
                config.database(),
                config.runs(),
                config);
    }

    public Path bash() {
        return config == null ? null : config.bash();
    }

    public int maxJobs() {
        return config == null ? DEFAULT_JOBS : config.maxJobs();
    }

    public ServerSettings(
            String host, int port, Path stateFile, Path directory, Path database, Path runs) {
        this(host, port, stateFile, directory, database, runs, null);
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

    public ServerSettings {
        if (!"127.0.0.1".equals(host) && !"localhost".equals(host)) {
            throw new IllegalArgumentException("Server must bind loopback, not " + host);
        }
        if (port < 0 || port > 65535) {
            throw new IllegalArgumentException("Port must be between 0 and 65535, not " + port);
        }
        if (database == null || runs == null) {
            throw new IllegalArgumentException("Server needs database and run directory paths");
        }
    }
}
