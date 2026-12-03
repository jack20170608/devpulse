package io.github.devpulse.cli;

import io.github.devpulse.server.ServerMain;
import io.github.devpulse.server.config.AppConfig;
import io.github.devpulse.server.config.ServerPaths;
import io.github.devpulse.server.state.ServerState;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.regex.Pattern;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Spec;

/**
 * Run and inspect the local server.
 *
 * <p>One instance per user on a fixed port: the state file records the pid and port, so a second
 * {@code start} can tell a live server from a stale record.
 */
@Command(
        name = "server",
        mixinStandardHelpOptions = true,
        versionProvider = VersionProvider.class,
        description = "Run the local web server that executes tasks.",
        subcommands = {
            ServerCommand.Start.class,
            ServerCommand.Run.class,
            ServerSubmitCommand.class,
            ServerCommand.Status.class,
            ServerCommand.Stop.class
        })
public final class ServerCommand implements Runnable {
    @Spec private CommandSpec spec;

    @Override
    public void run() {
        spec.commandLine().usage(spec.commandLine().getOut());
    }

    /** Shared by the two forms that actually bind the port. */
    private abstract static class Binding implements Callable<Integer> {
        @Spec CommandSpec spec;

        @Option(
                names = "--config",
                description = "Configuration file (default: ~/.devpulse/config.conf).")
        Path configFile;

        @Option(names = "--port", description = "Port to bind (default: from configuration).")
        Integer port;

        @Option(
                names = "--no-browser-auth",
                description =
                        "Disable browser token authentication. WARNING: local processes can access"
                                + " the server API.")
        boolean noBrowserAuth;

        @Option(
                names = "--directory",
                description =
                        "Workspace directory for the doctor report (default: from"
                                + " configuration).")
        Path directory;

        Integer fail(String message, int code) {
            spec.commandLine().getErr().println("devpulse: " + message);
            return code;
        }

        AppConfig config() {
            return AppConfig.load(configFile, port, directory);
        }

        /** The process to spawn: ServerMain for a JAR, the subcommand for a native binary. */
        java.util.List<String> serverCommand(java.util.List<String> self, AppConfig config) {
            var command = new java.util.ArrayList<String>();
            if (self.size() >= 3 && "-jar".equals(self.get(1))) {
                command.add(self.get(0));
                command.add("-cp");
                command.add(self.get(2));
                command.add(ServerMain.class.getName());
            } else {
                command.addAll(self);
                command.add("server");
                command.add("run");
            }
            command.add("--port");
            command.add(Integer.toString(config.port()));
            command.add("--directory");
            command.add(config.runDirectory().toAbsolutePath().toString());
            command.add("--config");
            command.add(
                    (configFile == null ? AppConfig.defaultFile() : configFile)
                            .toAbsolutePath()
                            .toString());
            if (noBrowserAuth) {
                command.add("--no-browser-auth");
            }
            return command;
        }
    }

    private static final Pattern TOKEN_URL = Pattern.compile("(http://\\S+\\?token=\\S+)");

    /** The token URL can be logged just after the state file is written; give it a moment. */
    private static Optional<String> waitForLoginUrl(Path log, String bootId) {
        var deadline = System.nanoTime() + 2_000_000_000L;
        while (System.nanoTime() < deadline) {
            var found = loginUrl(log, bootId);
            if (found.isPresent()) {
                return found;
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                return Optional.empty();
            }
        }
        return Optional.empty();
    }

    private static Optional<String> loginUrl(Path log, String bootId) {
        try (var lines = Files.lines(log)) {
            return lines.filter(line -> line.contains(bootId))
                    .flatMap(line ->
                            TOKEN_URL.matcher(line).results().map(result -> result.group(1)))
                    .reduce((first, second) -> second);
        } catch (IOException exception) {
            return Optional.empty();
        }
    }

    /**
     * The command that re-launches this program.
     *
     * <p>A native binary is its own command. A JAR must be re-launched through the same Java
     * runtime, because the process command alone would be {@code java} without the {@code -jar}.
     */
    private static java.util.Optional<java.util.List<String>> selfCommand() {
        var command = ProcessHandle.current().info().command();
        if (command.isPresent() && !command.get().endsWith("java")) {
            return java.util.Optional.of(java.util.List.of(command.get()));
        }
        try {
            var location = ServerCommand.class.getProtectionDomain().getCodeSource().getLocation();
            var jar = java.nio.file.Path.of(location.toURI());
            var javaBin = java.nio.file.Path.of(System.getProperty("java.home"), "bin", "java");
            if (java.nio.file.Files.isRegularFile(javaBin)
                    && java.nio.file.Files.isRegularFile(jar)) {
                return java.util.Optional.of(
                        java.util.List.of(javaBin.toString(), "-jar", jar.toString()));
            }
        } catch (RuntimeException | java.net.URISyntaxException ignored) {
            // Fall through: the caller reports that start needs the foreground form.
        }
        return java.util.Optional.empty();
    }

    /** Start in the background and return once the server answers. */
    @Command(
            name = "start",
            mixinStandardHelpOptions = true,
            versionProvider = VersionProvider.class,
            description = "Start the server in the background.")
    public static final class Start extends Binding {
        @Override
        public Integer call() {
            var out = spec.commandLine().getOut();
            AppConfig config;
            try {
                config = config();
            } catch (IllegalArgumentException exception) {
                return fail(exception.getMessage(), ExitCodes.USAGE);
            }
            var paths = ServerPaths.defaults();
            var existing = ServerState.read(paths.state());
            if (existing.isPresent()
                    && ProcessHandle.of(existing.get().pid())
                            .map(ProcessHandle::isAlive)
                            .orElse(false)) {
                out.println(
                        "Server already running on http://127.0.0.1:"
                                + existing.get().port()
                                + " (pid "
                                + existing.get().pid()
                                + ")");
                if (noBrowserAuth) {
                    out.println(
                            "Start options are not applied to an already running server; stop it"
                                    + " first to change its mode.");
                }
                return ExitCodes.OK;
            }
            var self = selfCommand();
            if (self.isEmpty()) {
                return fail(
                        "cannot locate this executable; run 'devpulse server run' in the foreground",
                        ExitCodes.INFRASTRUCTURE);
            }
            try {
                Files.createDirectories(paths.home());
                var log = paths.home().resolve("server.log");
                var command = serverCommand(self.get(), config);
                var process =
                        new ProcessBuilder(command)
                                .redirectOutput(ProcessBuilder.Redirect.appendTo(log.toFile()))
                                .redirectErrorStream(true)
                                .start();
                var deadline = System.nanoTime() + 10_000_000_000L;
                while (System.nanoTime() < deadline) {
                    var state = ServerState.read(paths.state());
                    if (state.isPresent() && state.get().pid() == process.pid()) {
                        out.println(
                                "devpulse server started on http://127.0.0.1:"
                                        + state.get().port()
                                        + " (pid "
                                        + process.pid()
                                        + ")");
                        if (noBrowserAuth) {
                            out.println(
                                    "WARNING: Browser authentication is disabled; any local"
                                            + " process can access the server API.");
                            out.println("Dashboard: http://127.0.0.1:" + state.get().port() + "/");
                        } else {
                            var login = waitForLoginUrl(log, state.get().bootId());
                            out.println(
                                    login.map(url ->
                                                    "Open "
                                                            + url
                                                            + " to authenticate this"
                                                            + " browser.")
                                            .orElse(
                                                    "Open the URL in "
                                                            + log
                                                            + " to authenticate this browser."));
                        }
                        return ExitCodes.OK;
                    }
                    if (!process.isAlive()) {
                        return fail(
                                "server exited during startup; see "
                                        + paths.home().resolve("server.log"),
                                ExitCodes.INFRASTRUCTURE);
                    }
                    Thread.sleep(100);
                }
                return fail(
                        "server did not become ready; see " + paths.home().resolve("server.log"),
                        ExitCodes.INFRASTRUCTURE);
            } catch (IOException exception) {
                return fail(
                        "cannot start the server: " + exception.getMessage(),
                        ExitCodes.INFRASTRUCTURE);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                return ExitCodes.INTERRUPTED;
            }
        }
    }

    /** Start in the foreground; Ctrl+C stops it. */
    @Command(
            name = "run",
            mixinStandardHelpOptions = true,
            versionProvider = VersionProvider.class,
            description = "Run the server in the foreground.")
    public static final class Run extends Binding {
        @Override
        public Integer call() {
            AppConfig config;
            try {
                config = config();
            } catch (IllegalArgumentException exception) {
                return fail(exception.getMessage(), ExitCodes.USAGE);
            }
            return ServerMain.serve(config, noBrowserAuth) == 0
                    ? ExitCodes.OK
                    : ExitCodes.INFRASTRUCTURE;
        }
    }

    /** Report whether a server is recorded as running. */
    @Command(
            name = "status",
            mixinStandardHelpOptions = true,
            versionProvider = VersionProvider.class,
            description = "Show whether a server is running.")
    public static final class Status implements Callable<Integer> {
        @Spec private CommandSpec spec;

        @Override
        public Integer call() {
            var out = spec.commandLine().getOut();
            var state = ServerState.read(ServerPaths.defaults().state());
            if (state.isEmpty()) {
                out.println("No server recorded. Start one with: devpulse server start");
                return ExitCodes.OK;
            }
            var recorded = state.get();
            var alive = ProcessHandle.of(recorded.pid()).map(ProcessHandle::isAlive).orElse(false);
            out.println(
                    (alive ? "Running" : "Not running (stale state)")
                            + ": pid "
                            + recorded.pid()
                            + ", port "
                            + recorded.port()
                            + ", version "
                            + recorded.version()
                            + ", started "
                            + recorded.startedAt());
            if (alive) {
                out.println("URL: http://127.0.0.1:" + recorded.port() + "/");
            }
            return ExitCodes.OK;
        }
    }

    /** Ask a recorded server to stop; the process gets a normal termination request. */
    @Command(
            name = "stop",
            mixinStandardHelpOptions = true,
            versionProvider = VersionProvider.class,
            description = "Stop the recorded server.")
    public static final class Stop implements Callable<Integer> {
        @Spec private CommandSpec spec;

        @Override
        public Integer call() {
            var out = spec.commandLine().getOut();
            var err = spec.commandLine().getErr();
            var paths = ServerPaths.defaults();
            var state = ServerState.read(paths.state());
            if (state.isEmpty()) {
                out.println("No server recorded.");
                return ExitCodes.OK;
            }
            var recorded = state.get();
            var handle = ProcessHandle.of(recorded.pid());
            if (handle.isEmpty() || !handle.get().isAlive()) {
                out.println("Server is not running; clearing stale state.");
                try {
                    recorded.delete(paths.state());
                } catch (IOException exception) {
                    err.println("devpulse: " + exception.getMessage());
                    return ExitCodes.INFRASTRUCTURE;
                }
                return ExitCodes.OK;
            }
            var process = handle.get();
            process.destroy();
            try {
                process.onExit().get(5, java.util.concurrent.TimeUnit.SECONDS);
                recorded.delete(paths.state());
                out.println("Stopped server " + recorded.pid() + ".");
            } catch (java.util.concurrent.TimeoutException exception) {
                out.println(
                        "Asked server " + recorded.pid() + " to stop; it is still shutting down.");
            } catch (java.util.concurrent.ExecutionException exception) {
                out.println("Server " + recorded.pid() + " exited with an error.");
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                return ExitCodes.INTERRUPTED;
            } catch (IOException exception) {
                err.println("devpulse: " + exception.getMessage());
                return ExitCodes.INFRASTRUCTURE;
            }
            return ExitCodes.OK;
        }
    }
}
