package io.github.devpulse.server.config;

import com.typesafe.config.Config;
import com.typesafe.config.ConfigException;
import com.typesafe.config.ConfigFactory;
import com.typesafe.config.ConfigParseOptions;
import com.typesafe.config.ConfigResolveOptions;
import io.github.devpulse.server.opencode.OpencodeConfig;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * The application configuration: defaults, environment, and one HOCON file. The daemon only takes a
 * {@code -c} file selector; every other setting lives in that file.
 *
 * <p>Precedence is intentionally fixed: configuration file &gt; environment &gt; built-in default.
 * Discovery is limited to the project {@code .devpulse/server.conf} and the user {@code
 * ~/.devpulse/server.conf}; a missing file means defaults. A malformed file is an error rather than
 * a silent fallback, because a typo in a port should never start the server somewhere unexpected.
 *
 * <p>The global record owns the sub-configurations; each subsystem can stay unaware of where its
 * values came from. Every resolved value records its source so {@code doctor} and {@code server
 * config show} can explain the outcome.
 */
public record AppConfig(
        WebConfig web,
        RunConfig run,
        LogConfig log,
        StorageConfig storage,
        OpencodeConfig opencode,
        Path stateFile,
        Path file,
        Map<String, String> sources) {

    public AppConfig {
        Objects.requireNonNull(web);
        Objects.requireNonNull(run);
        Objects.requireNonNull(log);
        Objects.requireNonNull(storage);
        Objects.requireNonNull(opencode);
        Objects.requireNonNull(stateFile);
        sources = Map.copyOf(sources);
    }

    /** An isolated loopback server on an ephemeral port, without a configuration file. */
    public static AppConfig embedded(Path stateFile, Path directory) {
        var home = stateFile.toAbsolutePath().getParent();
        return new AppConfig(
                new WebConfig("127.0.0.1", 0, true),
                new RunConfig(directory, null, RunConfig.DEFAULT_MAX_JOBS),
                LogConfig.defaults(),
                new StorageConfig(home.resolve("server.mv.db"), home.resolve("runs")),
                OpencodeConfig.defaults(),
                stateFile,
                null,
                Map.of());
    }

    public static final List<String> KEYS =
            List.of(
                    "server.host",
                    "server.port",
                    "server.browser-auth",
                    "run.directory",
                    "run.bash",
                    "run.max-jobs",
                    "log.level",
                    "storage.database",
                    "storage.runs",
                    "opencode.mode",
                    "opencode.url",
                    "opencode.password",
                    "opencode.bridge-root");

    private static final Config DEFAULTS = loadDefaults();
    private static final Pattern ENV_CONFIG_KEY = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");

    private static Config loadDefaults() {
        var defaults =
                ConfigFactory.parseResources(
                        "config/server-default.conf",
                        ConfigParseOptions.defaults().setAllowMissing(false));
        if (!defaults.hasPath("devpulse.server.host")) {
            throw new IllegalStateException("missing config/server-default.conf");
        }
        return defaults;
    }

    /** Command-line values. Every field is nullable; {@code null} means "not supplied". */
    public record Overrides(
            String host,
            Integer port,
            Path runDirectory,
            Path bash,
            Integer maxJobs,
            String logLevel,
            Path database,
            Path runs,
            String opencodeMode,
            URI opencodeUrl,
            String opencodePassword,
            Path opencodeBridgeRoot) {

        public static Overrides none() {
            return new Overrides(
                    null, null, null, null, null, null, null, null, null, null, null, null);
        }
    }

    /** Local configuration target used by the config command when no target is given. */
    public static Path localFile() {
        return Path.of(".devpulse", "server.conf").toAbsolutePath().normalize();
    }

    /** Global configuration target used by {@code -g}. */
    public static Path globalFile() {
        return Path.of(System.getProperty("user.home"), ".devpulse", "server.conf")
                .toAbsolutePath()
                .normalize();
    }

    /**
     * Loads the configuration with command-line overrides and process environment.
     *
     * @param file the explicit configuration file, or {@code null} to discover {@code
     *     .devpulse/server.conf} and then {@code ~/.devpulse/server.conf}
     * @param portOverride a port from the command line, or {@code null}
     * @param directoryOverride a run directory from the command line, or {@code null}
     */
    public static AppConfig load(Path file, Integer portOverride, Path directoryOverride) {
        return loadWithEnvironment(
                file,
                new Overrides(
                        null,
                        portOverride,
                        directoryOverride,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null),
                System.getenv());
    }

    public static AppConfig load(Path file, Overrides overrides) {
        return loadWithEnvironment(file, overrides, System.getenv());
    }

    /** Load an explicitly selected file; unlike discovery, a missing path is an error. */
    public static AppConfig loadExplicit(Path file, Overrides overrides) {
        if (file == null) {
            throw new IllegalArgumentException("an explicit configuration file is required");
        }
        return loadInternal(file, overrides, System.getenv(), true);
    }

    /**
     * Visible for tests: pass an explicit environment so precedence can be tested without mutating
     * the process environment.
     */
    public static AppConfig loadWithEnvironment(
            Path file, Overrides overrides, Map<String, String> environment) {
        return loadInternal(file, overrides, environment, false);
    }

    private static AppConfig loadInternal(
            Path file, Overrides overrides, Map<String, String> environment, boolean explicit) {
        var cli = overrides == null ? Overrides.none() : overrides;
        var env = environment == null ? Map.<String, String>of() : environment;
        var path = chooseFile(file);
        var missing = Files.notExists(path, LinkOption.NOFOLLOW_LINKS);
        if (explicit && missing) {
            throw new IllegalArgumentException("Configuration file does not exist: " + path);
        }
        if (!missing && !Files.isRegularFile(path)) {
            throw new IllegalArgumentException("Configuration is not a regular file: " + path);
        }
        try {
            var persisted =
                    missing
                            ? ConfigFactory.empty()
                            : ConfigFactory.parseFile(
                                            path.toFile(),
                                            ConfigParseOptions.defaults().setAllowMissing(false))
                                    .resolveWith(
                                            environmentConfig(env),
                                            ConfigResolveOptions.defaults()
                                                    .setUseSystemEnvironment(false));
            return resolve(path, persisted, cli, env);
        } catch (ConfigException exception) {
            throw new IllegalArgumentException(
                    "cannot read configuration " + path + ": " + exception.getMessage(), exception);
        }
    }

    /** Validate a proposed edit using the same rules as startup, without writing it. */
    public static void validate(Path path, Config persisted) {
        resolve(
                path.toAbsolutePath().normalize(),
                persisted.resolveWith(
                        environmentConfig(System.getenv()),
                        ConfigResolveOptions.defaults().setUseSystemEnvironment(false)),
                Overrides.none(),
                System.getenv());
    }

    private static Path chooseFile(Path file) {
        if (file != null) {
            return file.toAbsolutePath().normalize();
        }
        var local = localFile();
        if (Files.isRegularFile(local, LinkOption.NOFOLLOW_LINKS)) {
            return local;
        }
        var global = globalFile();
        if (Files.isRegularFile(global, LinkOption.NOFOLLOW_LINKS)) {
            return global;
        }
        return local;
    }

    private static Config environmentConfig(Map<String, String> environment) {
        var values = new LinkedHashMap<String, String>();
        environment.forEach((name, value) -> {
            if (name != null && value != null && ENV_CONFIG_KEY.matcher(name).matches()) {
                values.put(name, value);
            }
        });
        return ConfigFactory.parseMap(values);
    }

    private static AppConfig resolve(
            Path path, Config persisted, Overrides cli, Map<String, String> environment) {
        var sources = new LinkedHashMap<String, String>();
        var paths = ServerPaths.defaults();
        var defaults = DEFAULTS.resolveWith(ConfigFactory.systemProperties());
        var defaultHost = defaults.getString("devpulse.server.host");
        var defaultPort = defaults.getInt("devpulse.server.port");
        var defaultBrowserAuth = defaults.getBoolean("devpulse.server.browser-auth");
        var defaultDirectory = Path.of(defaults.getString("devpulse.run.directory"));
        var defaultBash =
                "auto".equals(defaults.getString("devpulse.run.bash"))
                        ? null
                        : Path.of(defaults.getString("devpulse.run.bash"));
        var defaultMaxJobs = defaults.getInt("devpulse.run.max-jobs");
        var defaultLogLevel = defaults.getString("devpulse.log.level");
        var defaultDatabase = Path.of(defaults.getString("devpulse.storage.database"));
        var defaultRuns = Path.of(defaults.getString("devpulse.storage.runs"));
        var defaultOpencodeMode = defaults.getString("devpulse.opencode.mode");
        var defaultOpencodeUrl = defaults.getString("devpulse.opencode.url");
        var defaultBridgeRoot = Path.of(defaults.getString("devpulse.opencode.bridge-root"));

        var host =
                text(
                        "server.host",
                        cli.host(),
                        defaultHost,
                        path,
                        persisted,
                        environment,
                        "DEVPULSE_SERVER_HOST",
                        sources);
        var port =
                integer(
                        "server.port",
                        cli.port(),
                        defaultPort,
                        path,
                        persisted,
                        environment,
                        "DEVPULSE_SERVER_PORT",
                        sources);
        var browserAuth =
                bool(
                        "server.browser-auth",
                        defaultBrowserAuth,
                        path,
                        persisted,
                        environment,
                        "DEVPULSE_SERVER_BROWSER_AUTH",
                        sources);
        var runDirectory =
                pathValue(
                        "run.directory",
                        cli.runDirectory(),
                        defaultDirectory,
                        path,
                        persisted,
                        environment,
                        "DEVPULSE_RUN_DIRECTORY",
                        sources,
                        false,
                        false);
        var bash =
                pathValue(
                        "run.bash",
                        cli.bash(),
                        defaultBash,
                        path,
                        persisted,
                        environment,
                        "DEVPULSE_RUN_BASH",
                        sources,
                        true,
                        true);
        var maxJobs =
                integer(
                        "run.max-jobs",
                        cli.maxJobs(),
                        defaultMaxJobs,
                        path,
                        persisted,
                        environment,
                        "DEVPULSE_RUN_MAX_JOBS",
                        sources);
        var logLevel =
                text(
                        "log.level",
                        cli.logLevel(),
                        defaultLogLevel,
                        path,
                        persisted,
                        environment,
                        "DEVPULSE_LOG_LEVEL",
                        sources);
        var database =
                pathValue(
                        "storage.database",
                        cli.database(),
                        defaultDatabase,
                        path,
                        persisted,
                        environment,
                        "DEVPULSE_STORAGE_DATABASE",
                        sources,
                        false,
                        true);
        var runs =
                pathValue(
                        "storage.runs",
                        cli.runs(),
                        defaultRuns,
                        path,
                        persisted,
                        environment,
                        "DEVPULSE_STORAGE_RUNS",
                        sources,
                        false,
                        true);
        var opencodeMode =
                text(
                        "opencode.mode",
                        cli.opencodeMode(),
                        defaultOpencodeMode,
                        path,
                        persisted,
                        environment,
                        "DEVPULSE_OPENCODE_MODE",
                        sources);
        var opencodeUrl =
                text(
                        "opencode.url",
                        cli.opencodeUrl() == null ? null : cli.opencodeUrl().toString(),
                        defaultOpencodeUrl,
                        path,
                        persisted,
                        environment,
                        "DEVPULSE_OPENCODE_URL",
                        sources);
        var opencodePassword =
                text(
                        "opencode.password",
                        cli.opencodePassword(),
                        null,
                        path,
                        persisted,
                        environment,
                        "DEVPULSE_OPENCODE_PASSWORD",
                        sources);
        var bridgeRoot =
                pathValue(
                        "opencode.bridge-root",
                        cli.opencodeBridgeRoot(),
                        defaultBridgeRoot,
                        path,
                        persisted,
                        environment,
                        "DEVPULSE_OPENCODE_BRIDGE_ROOT",
                        sources,
                        false,
                        true);

        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException(
                    "server.port must be between 1 and 65535, not " + port);
        }
        var web = new WebConfig(host, port, browserAuth);
        var runConfig = new RunConfig(runDirectory, bash, maxJobs);
        var logConfig = new LogConfig(logLevel);
        var storageConfig = new StorageConfig(database, runs);
        var opencode =
                new OpencodeConfig(
                        parseMode(opencodeMode),
                        parseUri(opencodeUrl),
                        blankToNull(opencodePassword),
                        bridgeRoot);
        return new AppConfig(
                web, runConfig, logConfig, storageConfig, opencode, paths.state(), path, sources);
    }

    private static String text(
            String key,
            String cli,
            String defaultValue,
            Path path,
            Config persisted,
            Map<String, String> environment,
            String envName,
            Map<String, String> sources) {
        if (cli != null) {
            sources.put(key, "command line");
            return cli;
        }
        var hoconKey = "devpulse." + key;
        if (persisted.hasPath(hoconKey)) {
            sources.put(key, path.toString());
            return persisted.getString(hoconKey);
        }
        var fromEnv = environment.get(envName);
        if (fromEnv != null && !fromEnv.isBlank()) {
            sources.put(key, "environment (" + envName + ")");
            return fromEnv;
        }
        sources.put(key, "default");
        return defaultValue != null ? defaultValue : null;
    }

    private static boolean bool(
            String key,
            boolean defaultValue,
            Path path,
            Config persisted,
            Map<String, String> environment,
            String envName,
            Map<String, String> sources) {
        var hoconKey = "devpulse." + key;
        if (persisted.hasPath(hoconKey)) {
            sources.put(key, path.toString());
            try {
                return persisted.getBoolean(hoconKey);
            } catch (ConfigException.WrongType exception) {
                throw new IllegalArgumentException(hoconKey + " must be true or false", exception);
            }
        }
        var fromEnv = environment.get(envName);
        if (fromEnv != null && !fromEnv.isBlank()) {
            sources.put(key, "environment (" + envName + ")");
            if ("true".equalsIgnoreCase(fromEnv) || "false".equalsIgnoreCase(fromEnv)) {
                return Boolean.parseBoolean(fromEnv);
            }
            throw new IllegalArgumentException(envName + " must be true or false");
        }
        sources.put(key, "default");
        return defaultValue;
    }

    private static int integer(
            String key,
            Integer cli,
            int defaultValue,
            Path path,
            Config persisted,
            Map<String, String> environment,
            String envName,
            Map<String, String> sources) {
        if (cli != null) {
            sources.put(key, "command line");
            return cli;
        }
        var hoconKey = "devpulse." + key;
        if (persisted.hasPath(hoconKey)) {
            sources.put(key, path.toString());
            try {
                return persisted.getInt(hoconKey);
            } catch (ConfigException.WrongType exception) {
                throw new IllegalArgumentException(hoconKey + " must be an integer", exception);
            }
        }
        var fromEnv = environment.get(envName);
        if (fromEnv != null && !fromEnv.isBlank()) {
            sources.put(key, "environment (" + envName + ")");
            try {
                return Integer.parseInt(fromEnv.trim());
            } catch (NumberFormatException exception) {
                throw new IllegalArgumentException(
                        envName + " must be an integer, not " + fromEnv, exception);
            }
        }
        sources.put(key, "default");
        return defaultValue;
    }

    private static Path pathValue(
            String key,
            Path cli,
            Path defaultValue,
            Path path,
            Config persisted,
            Map<String, String> environment,
            String envName,
            Map<String, String> sources,
            boolean autoAllowed,
            boolean requireAbsolute) {
        String raw;
        if (cli != null) {
            sources.put(key, "command line");
            raw = cli.toString();
        } else {
            var hoconKey = "devpulse." + key;
            if (persisted.hasPath(hoconKey)) {
                sources.put(key, path.toString());
                raw = persisted.getString(hoconKey);
            } else {
                var fromEnv = environment.get(envName);
                if (fromEnv != null && !fromEnv.isBlank()) {
                    sources.put(key, "environment (" + envName + ")");
                    raw = fromEnv;
                } else {
                    sources.put(key, "default");
                    return defaultValue;
                }
            }
        }
        if (raw == null || raw.isBlank()) {
            if (defaultValue == null) {
                return null;
            }
            throw new IllegalArgumentException(key + " must not be blank");
        }
        if (autoAllowed && "auto".equals(raw)) {
            return null;
        }
        var candidate = Path.of(raw);
        if (requireAbsolute && !candidate.isAbsolute()) {
            throw new IllegalArgumentException(key + " must be an absolute path, not " + raw);
        }
        return candidate.normalize();
    }

    private static OpencodeConfig.Mode parseMode(String raw) {
        try {
            return OpencodeConfig.Mode.valueOf(raw.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException(
                    "opencode.mode must be direct or bridge, not " + raw, exception);
        }
    }

    private static URI parseUri(String raw) {
        try {
            var uri = URI.create(raw);
            if (uri.getScheme() == null || uri.getHost() == null) {
                throw new IllegalArgumentException("opencode.url needs a scheme and host");
            }
            if (!"https".equalsIgnoreCase(uri.getScheme())
                    && !("http".equalsIgnoreCase(uri.getScheme()) && isLoopback(uri.getHost()))) {
                throw new IllegalArgumentException(
                        "opencode.url must use HTTPS unless it is loopback");
            }
            return uri;
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("invalid opencode.url: " + raw, exception);
        }
    }

    private static boolean isLoopback(String host) {
        if ("localhost".equalsIgnoreCase(host)) {
            return true;
        }
        if (!host.matches("127(?:\\.[0-9]{1,3}){3}")
                && !"::1".equals(host)
                && !"[::1]".equals(host)) {
            return false;
        }
        try {
            return InetAddress.getByName(host.replace("[", "").replace("]", ""))
                    .isLoopbackAddress();
        } catch (UnknownHostException exception) {
            return false;
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    /** The configuration file used, for messages. */
    public static String describe(Path file) {
        var path = file == null ? chooseFile(null) : file;
        return Files.isRegularFile(path) ? path.toString() : path + " (missing, using defaults)";
    }

    public String host() {
        return web.host();
    }

    public int port() {
        return web.port();
    }

    public Path runDirectory() {
        return run.directory();
    }

    public Path bash() {
        return run.bash();
    }

    public int maxJobs() {
        return run.maxJobs();
    }

    public String logLevel() {
        return log.level();
    }

    public Path database() {
        return storage.database();
    }

    public Path runs() {
        return storage.runs();
    }

    public Map<String, String> values() {
        var values = new LinkedHashMap<String, String>();
        values.put("server.host", host());
        values.put("server.port", Integer.toString(port()));
        values.put("server.browser-auth", Boolean.toString(web.browserAuth()));
        values.put("run.directory", runDirectory().toString());
        values.put("run.bash", bash() == null ? "auto" : bash().toString());
        values.put("run.max-jobs", Integer.toString(maxJobs()));
        values.put("log.level", logLevel());
        values.put("storage.database", database().toString());
        values.put("storage.runs", runs().toString());
        values.put("opencode.mode", opencode.mode().name().toLowerCase(Locale.ROOT));
        values.put("opencode.url", opencode.url().toString());
        values.put("opencode.bridge-root", opencode.bridgeRoot().toString());
        return values;
    }

    /** A human-readable view of effective settings, with the OpenCode password redacted. */
    public String dump() {
        var values = new LinkedHashMap<>(values());
        values.put(
                "opencode.password", opencode.password() == null ? "(not set)" : "(set, redacted)");
        var keyWidth = KEYS.stream().mapToInt(String::length).max().orElse(0);
        var output = new StringBuilder("Effective server configuration\n");
        output.append("  file: ").append(file == null ? "(embedded)" : describe(file)).append('\n');
        var format = "  %-" + keyWidth + "s = %s  [%s]%n";
        for (var key : KEYS) {
            output.append(
                    String.format(
                            Locale.ROOT,
                            format,
                            key,
                            values.get(key),
                            sources.getOrDefault(key, "default")));
        }
        return output.toString().stripTrailing();
    }
}
