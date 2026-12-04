package io.github.devpulse.cli;

import com.typesafe.config.ConfigFactory;
import com.typesafe.config.ConfigParseOptions;
import com.typesafe.config.ConfigRenderOptions;
import com.typesafe.config.ConfigValueFactory;
import io.github.devpulse.server.api.SystemResource;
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
        description = "Manage the server configuration for the next start.",
        subcommands = {
            ServerConfigCommand.Show.class,
            ServerConfigCommand.Set.class,
            ServerConfigCommand.Validate.class
        })
public final class ServerConfigCommand implements Runnable {
    @Spec CommandSpec spec;

    @Option(
            names = "--config",
            scope = ScopeType.INHERIT,
            description = "Configuration file (default: ~/.devpulse/config.conf).")
    Path file;

    private Path file() {
        return (file == null ? AppConfig.defaultFile() : file).toAbsolutePath().normalize();
    }

    @Override
    public void run() {
        spec.commandLine().usage(spec.commandLine().getOut());
    }

    @Command(
            name = "show",
            mixinStandardHelpOptions = true,
            description = "Show effective server settings and the settings for the next start.")
    static final class Show implements Callable<Integer> {
        @ParentCommand ServerConfigCommand parent;
        @Spec CommandSpec spec;

        @Override
        public Integer call() {
            try {
                var out = spec.commandLine().getOut();
                var running = ServerCommand.runningState();
                if (running.isPresent()) {
                    var state = running.orElseThrow();
                    var effective =
                            ServerCommand.read(
                                    state,
                                    "/api/server/config",
                                    SystemResource.Configuration.class);
                    if (!state.bootId().equals(effective.bootId())) {
                        throw new IOException("The server boot ID does not match.");
                    }
                    out.println("Effective server settings (boot " + effective.bootId() + "):");
                    if (effective.file() != null) {
                        out.println("Startup file: " + effective.file());
                    }
                    print(effective.values(), effective.sources());
                } else {
                    out.println("Effective server settings: no running server.");
                }
                var config = AppConfig.load(parent.file(), null, null);
                out.println(
                        "Configuration for the next server start (without command-line overrides): "
                                + config.file());
                print(config.values(), config.sources());
                return 0;
            } catch (IOException | RuntimeException exception) {
                spec.commandLine().getErr().println("server config: " + exception.getMessage());
                return 1;
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                return ExitCodes.INTERRUPTED;
            }
        }

        private void print(Map<String, String> values, Map<String, String> sources) {
            var out = spec.commandLine().getOut();
            values.forEach((key, value) ->
                    out.println(
                            key
                                    + " = "
                                    + value
                                    + (sources.containsKey(key)
                                            ? " (" + sources.get(key) + ")"
                                            : "")));
        }
    }

    @Command(name = "validate", mixinStandardHelpOptions = true, description = "Validate settings.")
    static final class Validate implements Callable<Integer> {
        @ParentCommand ServerConfigCommand parent;
        @Spec CommandSpec spec;

        @Override
        public Integer call() {
            try {
                AppConfig.load(parent.file(), null, null);
                spec.commandLine()
                        .getOut()
                        .println("Server configuration is valid: " + parent.file());
                return 0;
            } catch (RuntimeException exception) {
                spec.commandLine().getErr().println("server config: " + exception.getMessage());
                return 1;
            }
        }
    }

    @Command(name = "set", mixinStandardHelpOptions = true, description = "Set a next-start value.")
    static final class Set implements Callable<Integer> {
        @ParentCommand ServerConfigCommand parent;
        @Spec CommandSpec spec;

        @Parameters(index = "0", description = "Setting key.")
        String key;

        @Parameters(index = "1", description = "Setting value.")
        String value;

        @Override
        public Integer call() {
            try {
                if (!AppConfig.KEYS.contains(key)) {
                    throw new IllegalArgumentException("Unknown setting: " + key);
                }
                Object typed =
                        switch (key) {
                            case "server.port", "run.max-jobs" -> Integer.parseInt(value);
                            default -> value;
                        };
                var file = parent.file();
                Files.createDirectories(file.getParent());
                var lockFile = file.resolveSibling(file.getFileName() + ".lock");
                try (var channel =
                                FileChannel.open(
                                        lockFile,
                                        StandardOpenOption.CREATE,
                                        StandardOpenOption.WRITE);
                        var ignored = channel.lock()) {
                    var missing = Files.notExists(file, LinkOption.NOFOLLOW_LINKS);
                    if (!missing && !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                        throw new IOException("Configuration is not a regular file: " + file);
                    }
                    var config =
                            missing
                                    ? ConfigFactory.empty()
                                    : ConfigFactory.parseFile(
                                            file.toFile(),
                                            ConfigParseOptions.defaults().setAllowMissing(false));
                    var updated =
                            config.withValue(
                                    "devpulse." + key, ConfigValueFactory.fromAnyRef(typed));
                    AppConfig.validate(file, updated);
                    var temporary =
                            Files.createTempFile(file.getParent(), ".devpulse-config-", ".tmp");
                    try {
                        Files.writeString(
                                temporary,
                                updated.root()
                                        .render(ConfigRenderOptions.defaults().setJson(false)));
                        if (Files.exists(file)
                                && Files.getFileAttributeView(
                                                file,
                                                java.nio.file.attribute.PosixFileAttributeView
                                                        .class)
                                        != null) {
                            Files.setPosixFilePermissions(
                                    temporary, Files.getPosixFilePermissions(file));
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
                spec.commandLine()
                        .getOut()
                        .println("Configuration updated; restart the server to apply it.");
                return 0;
            } catch (IOException | RuntimeException exception) {
                spec.commandLine().getErr().println("server config: " + exception.getMessage());
                return 1;
            }
        }
    }
}
