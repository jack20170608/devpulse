package io.github.devpulse.cli;

import com.typesafe.config.Config;
import com.typesafe.config.ConfigFactory;
import com.typesafe.config.ConfigParseOptions;
import com.typesafe.config.ConfigRenderOptions;
import com.typesafe.config.ConfigValueFactory;
import io.github.devpulse.server.config.AppConfig;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Map;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.ParentCommand;
import picocli.CommandLine.ScopeType;
import picocli.CommandLine.Spec;

@Command(
        name = "config",
        mixinStandardHelpOptions = true,
        description = "Manage server.conf for the next server start.",
        subcommands = {
            ServerConfigCommand.Show.class,
            ServerConfigCommand.Set.class,
            ServerConfigCommand.Unset.class,
            ServerConfigCommand.Validate.class
        })
public final class ServerConfigCommand implements Runnable {
    @Spec CommandSpec spec;

    @Option(
            names = {"-g", "--global"},
            scope = ScopeType.INHERIT,
            description = "Use ~/.devpulse/server.conf instead of the local target.")
    boolean global;

    @Override
    public void run() {
        spec.commandLine().usage(spec.commandLine().getOut());
    }

    Path target(Path explicit) {
        if (global && explicit != null) {
            throw new IllegalArgumentException("use either a target file or -g, not both");
        }
        if (global) {
            return AppConfig.globalFile();
        }
        return (explicit == null ? AppConfig.localFile() : explicit).toAbsolutePath().normalize();
    }

    static Config read(Path file) throws IOException {
        if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) {
            return ConfigFactory.empty();
        }
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Configuration is not a regular file: " + file);
        }
        return ConfigFactory.parseFile(
                file.toFile(), ConfigParseOptions.defaults().setAllowMissing(false));
    }

    static void write(Path file, Config config) throws IOException {
        Files.createDirectories(file.getParent());
        var temporary = Files.createTempFile(file.getParent(), ".devpulse-config-", ".tmp");
        try {
            Files.writeString(
                    temporary, config.root().render(ConfigRenderOptions.defaults().setJson(false)));
            if (Files.exists(file)
                    && Files.getFileAttributeView(
                                    file, java.nio.file.attribute.PosixFileAttributeView.class)
                            != null) {
                Files.setPosixFilePermissions(temporary, Files.getPosixFilePermissions(file));
            }
            Files.move(
                    temporary,
                    file,
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    static void update(Path file, java.util.function.Function<Config, Config> change)
            throws IOException {
        Files.createDirectories(file.getParent());
        var lockFile = file.resolveSibling(file.getFileName() + ".lock");
        try (var channel =
                        FileChannel.open(
                                lockFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                var ignored = channel.lock()) {
            var updated = change.apply(read(file));
            AppConfig.validate(file, updated);
            write(file, updated);
        }
    }

    @Command(
            name = "show",
            mixinStandardHelpOptions = true,
            description = "Show configured values; --all includes defaults and sources.")
    static final class Show implements Callable<Integer> {
        @ParentCommand ServerConfigCommand parent;
        @Spec CommandSpec spec;

        @Option(names = "--all", description = "Show every effective value, including defaults.")
        boolean all;

        @Parameters(index = "0", arity = "0..1", description = "Target server.conf.")
        Path target;

        @Override
        public Integer call() {
            try {
                var file = parent.target(target);
                var out = spec.commandLine().getOut();
                var exists = Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS);
                out.println("Configuration: " + file + (exists ? "" : " (missing; defaults)"));
                var config = AppConfig.loadWithEnvironment(file, null, Map.of());
                if (all) {
                    print(config.values(), config.sources(), true);
                    out.println(
                            "opencode.password = "
                                    + (config.opencode().password() == null ? "<unset>" : "<set>"));
                } else {
                    var configured =
                            config.values().entrySet().stream()
                                    .filter(entry ->
                                            file.toString()
                                                    .equals(config.sources().get(entry.getKey())))
                                    .toList();
                    if (configured.isEmpty()) {
                        out.println(
                                "No values set in this file; use --all for effective defaults.");
                    } else {
                        configured.forEach(entry -> print(entry, config.sources()));
                    }
                }
                return 0;
            } catch (RuntimeException exception) {
                spec.commandLine().getErr().println("server config: " + exception.getMessage());
                return 1;
            }
        }

        private void print(Map<String, String> values, Map<String, String> sources, boolean all) {
            values.forEach((key, value) ->
                    print(new java.util.AbstractMap.SimpleEntry<>(key, value), sources));
        }

        private void print(Map.Entry<String, String> entry, Map<String, String> sources) {
            var source = sources.get(entry.getKey());
            spec.commandLine()
                    .getOut()
                    .println(
                            entry.getKey()
                                    + " = "
                                    + entry.getValue()
                                    + (source == null ? "" : " (" + source + ")"));
        }
    }

    @Command(
            name = "validate",
            mixinStandardHelpOptions = true,
            description = "Validate server.conf.")
    static final class Validate implements Callable<Integer> {
        @ParentCommand ServerConfigCommand parent;
        @Spec CommandSpec spec;

        @Parameters(index = "0", arity = "0..1", description = "Target server.conf.")
        Path target;

        @Override
        public Integer call() {
            try {
                var file = parent.target(target);
                AppConfig.load(file, null, null);
                spec.commandLine().getOut().println("Server configuration is valid: " + file);
                return 0;
            } catch (RuntimeException exception) {
                spec.commandLine().getErr().println("server config: " + exception.getMessage());
                return 1;
            }
        }
    }

    @Command(
            name = "set",
            mixinStandardHelpOptions = true,
            description = "Set one server.conf key.")
    static final class Set implements Callable<Integer> {
        @ParentCommand ServerConfigCommand parent;
        @Spec CommandSpec spec;

        @Parameters(index = "0", description = "Setting key.")
        String key;

        @Parameters(index = "1", description = "Setting value.")
        String value;

        @Parameters(index = "2", arity = "0..1", description = "Target server.conf.")
        Path target;

        @Override
        public Integer call() {
            try {
                if (!AppConfig.KEYS.contains(key)) {
                    throw new IllegalArgumentException("Unknown setting: " + key);
                }
                Object typed =
                        switch (key) {
                            case "server.port", "run.max-jobs" -> Integer.parseInt(value);
                            case "server.browser-auth" -> {
                                if (!"true".equalsIgnoreCase(value)
                                        && !"false".equalsIgnoreCase(value)) {
                                    throw new IllegalArgumentException(
                                            "server.browser-auth must be true or false");
                                }
                                yield Boolean.parseBoolean(value);
                            }
                            default -> value;
                        };
                var file = parent.target(target);
                ServerConfigCommand.update(
                        file,
                        config ->
                                config.withValue(
                                        "devpulse." + key, ConfigValueFactory.fromAnyRef(typed)));
                spec.commandLine().getOut().println("Configuration updated: " + file);
                return 0;
            } catch (IOException | RuntimeException exception) {
                spec.commandLine().getErr().println("server config: " + exception.getMessage());
                return 1;
            }
        }
    }

    @Command(
            name = "unset",
            mixinStandardHelpOptions = true,
            description = "Remove one server.conf key.")
    static final class Unset implements Callable<Integer> {
        @ParentCommand ServerConfigCommand parent;
        @Spec CommandSpec spec;

        @Parameters(index = "0", description = "Setting key.")
        String key;

        @Parameters(index = "1", arity = "0..1", description = "Target server.conf.")
        Path target;

        @Override
        public Integer call() {
            try {
                if (!AppConfig.KEYS.contains(key)) {
                    throw new IllegalArgumentException("Unknown setting: " + key);
                }
                var file = parent.target(target);
                if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) {
                    throw new IOException("Configuration file does not exist: " + file);
                }
                if (!read(file).hasPathOrNull("devpulse." + key)) {
                    spec.commandLine().getOut().println("Not set: " + key + " in " + file);
                    return 0;
                }
                ServerConfigCommand.update(file, config -> config.withoutPath("devpulse." + key));
                spec.commandLine().getOut().println("Configuration updated: " + file);
                return 0;
            } catch (IOException | RuntimeException exception) {
                spec.commandLine().getErr().println("server config: " + exception.getMessage());
                return 1;
            }
        }
    }
}
