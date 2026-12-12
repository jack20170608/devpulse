package io.github.devpulse.cli;

import io.github.devpulse.server.ServerMain;
import io.github.devpulse.server.api.SystemResource;
import io.github.devpulse.server.config.AppConfig;
import io.github.devpulse.server.config.ServerPaths;
import io.github.devpulse.server.config.ServerSettings;
import io.github.devpulse.server.json.Json;
import io.github.devpulse.server.state.ServerState;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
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
            ServerConfigCommand.class,
            ServerCommand.Doctor.class,
            ServerCommand.Status.class,
            ServerCommand.Stop.class
        })
public final class ServerCommand implements Runnable {
    @Spec private CommandSpec spec;

    @Override
    public void run() {
        spec.commandLine().usage(spec.commandLine().getOut());
    }

    static Optional<ServerState> runningState() {
        return ServerState.read(ServerPaths.defaults().state())
                .filter(state ->
                        ProcessHandle.of(state.pid()).map(ProcessHandle::isAlive).orElse(false));
    }

    static HttpResponse<String> request(ServerState state, String path, boolean post)
            throws IOException, InterruptedException {
        var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
        var builder =
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + state.port() + path))
                        .header("X-Devpulse-Client", "devpulse-cli")
                        .header(SystemResource.BOOT_HEADER, state.bootId())
                        .timeout(Duration.ofSeconds(10));
        if (post) {
            builder.POST(HttpRequest.BodyPublishers.noBody());
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    static <T> T read(ServerState state, String path, Class<T> type)
            throws IOException, InterruptedException {
        var response = request(state, path, false);
        if (response.statusCode() != 200) {
            throw new IOException(
                    "Server returned HTTP " + response.statusCode() + ": " + response.body());
        }
        return Json.fromJson(response.body(), type);
    }

    @Command(
            name = "doctor",
            mixinStandardHelpOptions = true,
            description = "Check server Bash, workspace, and storage readiness.")
    public static final class Doctor implements Callable<Integer> {
        @Spec private CommandSpec spec;

        @Option(
                names = "--config",
                description = "Configuration file to inspect instead of the running server.")
        private Path configFile;

        @Option(
                names = "--format",
                defaultValue = "text",
                description = "Output format: ${COMPLETION-CANDIDATES}.")
        private OutputFormat format;

        @Override
        public Integer call() {
            var out = spec.commandLine().getOut();
            try {
                var running = configFile == null ? runningState() : Optional.<ServerState>empty();
                SystemResource.Doctor report;
                String heading;
                if (running.isPresent()) {
                    var state = running.orElseThrow();
                    report = read(state, "/api/doctor", SystemResource.Doctor.class);
                    if (!state.bootId().equals(report.bootId())) {
                        throw new IOException("The server boot ID does not match.");
                    }
                    heading = "Running server diagnostics (boot " + state.bootId() + "):";
                } else {
                    var config = AppConfig.load(configFile, null, null);
                    report = SystemResource.inspect(ServerSettings.from(config));
                    heading = "Next-start diagnostics in the current process: " + config.file();
                }
                if (format == OutputFormat.json) {
                    out.println(Json.toJson(report));
                } else {
                    printReport(out, heading, report);
                }
                if (Thread.currentThread().isInterrupted()) {
                    return ExitCodes.INTERRUPTED;
                }
                return report.error() == null
                                && report.checks().stream().allMatch(SystemResource.Check::ok)
                        ? ExitCodes.OK
                        : ExitCodes.ENVIRONMENT;
            } catch (IOException | RuntimeException exception) {
                if (format == OutputFormat.json) {
                    out.println(
                            Json.toJson(
                                    new SystemResource.Doctor(
                                            "doctor",
                                            null,
                                            null,
                                            exception.getMessage(),
                                            java.util.List.of(),
                                            null)));
                } else {
                    spec.commandLine().getErr().println("server doctor: " + exception.getMessage());
                }
                return ExitCodes.ENVIRONMENT;
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                return ExitCodes.INTERRUPTED;
            }
        }

        private static void printReport(
                java.io.PrintWriter out, String heading, SystemResource.Doctor report) {
            out.println(heading);
            if (report.environment() != null) {
                out.println("OK Bash: " + report.environment().bash());
                out.println(
                        "Java: "
                                + report.environment().java()
                                + " ("
                                + report.environment().os()
                                + ")");
            }
            if (report.error() != null) {
                out.println("FAIL environment: " + report.error());
            }
            for (var check : report.checks()) {
                out.println((check.ok() ? "OK " : "FAIL ") + check.name() + ": " + check.detail());
            }
            if (report.tools() != null) {
                out.println("Tools:");
                for (var tool : report.tools()) {
                    out.println(
                            "  "
                                    + tool.name()
                                    + ": "
                                    + (tool.available() ? tool.location() : "not found"));
                }
            }
        }
    }

    /** Shared by the two forms that actually bind the port. */
    private abstract static class Binding implements Callable<Integer> {
        @Spec CommandSpec spec;

        @Option(
                names = "--config",
                description = "Configuration file (default: ~/.devpulse/config.conf).")
        Path configFile;

        @Option(names = "--host", description = "Loopback host to bind.")
        String host;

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

        @Option(names = "--run-bash", description = "Bash executable, or auto.")
        Path bash;

        @Option(names = "--max-jobs", description = "Maximum concurrent jobs.")
        Integer maxJobs;

        @Option(names = "--log-level", description = "trace, debug, info, warn or error.")
        String logLevel;

        @Option(names = "--database", description = "H2 database base path.")
        Path database;

        @Option(names = "--runs", description = "Run data directory.")
        Path runs;

        @Option(names = "--opencode-mode", description = "direct or bridge.")
        String opencodeMode;

        @Option(names = "--opencode-url", description = "opencode serve URL.")
        String opencodeUrl;

        @Option(names = "--opencode-password", description = "opencode HTTP Basic password.")
        String opencodePassword;

        @Option(names = "--opencode-bridge-root", description = "Shared bridge root.")
        Path opencodeBridgeRoot;

        Integer fail(String message, int code) {
            spec.commandLine().getErr().println("devpulse: " + message);
            return code;
        }

        AppConfig config() {
            URI url = null;
            if (opencodeUrl != null) {
                try {
                    url = new URI(opencodeUrl);
                } catch (URISyntaxException exception) {
                    throw new IllegalArgumentException("--opencode-url must be a URI");
                }
            }
            return AppConfig.load(
                    configFile,
                    new AppConfig.Overrides(
                            host,
                            port,
                            directory,
                            bash,
                            maxJobs,
                            logLevel,
                            database,
                            runs,
                            opencodeMode,
                            url,
                            opencodePassword,
                            opencodeBridgeRoot));
        }

        /** The process to spawn: ServerMain for a JAR, the subcommand for a native binary. */
        java.util.List<String> serverCommand(java.util.List<String> self, AppConfig config) {
            var command = new java.util.ArrayList<String>();
            if (self.size() >= 3 && "-jar".equals(self.get(1))) {
                command.add(self.get(0));
                command.add("-Duser.home=" + System.getProperty("user.home"));
                command.add("-cp");
                command.add(self.get(2));
                command.add(ServerMain.class.getName());
            } else {
                command.addAll(self);
                command.add("server");
                command.add("run");
            }
            if (host != null) {
                command.add("--host");
                command.add(host);
            }
            if (port != null) {
                command.add("--port");
                command.add(Integer.toString(port));
            }
            if (directory != null) {
                command.add("--directory");
                command.add(directory.toAbsolutePath().toString());
            }
            if (bash != null) {
                command.add("--run-bash");
                command.add(bash.toAbsolutePath().toString());
            }
            if (maxJobs != null) {
                command.add("--max-jobs");
                command.add(Integer.toString(maxJobs));
            }
            if (logLevel != null) {
                command.add("--log-level");
                command.add(logLevel);
            }
            if (database != null) {
                command.add("--database");
                command.add(database.toAbsolutePath().toString());
            }
            if (runs != null) {
                command.add("--runs");
                command.add(runs.toAbsolutePath().toString());
            }
            if (opencodeMode != null) {
                command.add("--opencode-mode");
                command.add(opencodeMode);
            }
            if (opencodeUrl != null) {
                command.add("--opencode-url");
                command.add(opencodeUrl);
            }
            if (opencodePassword != null) {
                command.add("--opencode-password");
                command.add(opencodePassword);
            }
            if (opencodeBridgeRoot != null) {
                command.add("--opencode-bridge-root");
                command.add(opencodeBridgeRoot.toAbsolutePath().toString());
            }
            command.add("--config");
            command.add(config.file().toString());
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
        if (command.isPresent() && !isJavaLauncher(command.get())) {
            return java.util.Optional.of(java.util.List.of(command.get()));
        }
        try {
            var location = ServerCommand.class.getProtectionDomain().getCodeSource().getLocation();
            var jar = java.nio.file.Path.of(location.toURI());
            var javaBin =
                    command.map(Path::of)
                            .orElseGet(() -> {
                                var bin = Path.of(System.getProperty("java.home"), "bin");
                                var java = bin.resolve("java");
                                return Files.isRegularFile(java) ? java : bin.resolve("java.exe");
                            });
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

    private static boolean isJavaLauncher(String executable) {
        var name = Path.of(executable).getFileName().toString();
        return "java".equalsIgnoreCase(name) || "java.exe".equalsIgnoreCase(name);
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
                        "cannot locate this executable; run 'devpulse server run' in the"
                                + " foreground",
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

    /** Ask the server itself to check liveness and stop accepting new submissions. */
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
                    ServerState.clear(paths.state(), recorded.bootId());
                } catch (IOException exception) {
                    err.println("devpulse: " + exception.getMessage());
                    return ExitCodes.INFRASTRUCTURE;
                }
                return ExitCodes.OK;
            }
            try {
                var response = request(recorded, SystemResource.STOP_PATH, true);
                if (response.statusCode() != 202) {
                    err.println("Server refused to stop: " + response.body());
                    return ExitCodes.INFRASTRUCTURE;
                }
                handle.orElseThrow().onExit().get(5, java.util.concurrent.TimeUnit.SECONDS);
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
