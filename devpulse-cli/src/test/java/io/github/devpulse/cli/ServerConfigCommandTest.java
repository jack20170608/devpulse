package io.github.devpulse.cli;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.server.ServerBootstrap;
import io.github.devpulse.server.ServerContext;
import io.github.devpulse.server.config.AppConfig;
import io.github.devpulse.server.config.RunConfig;
import io.github.devpulse.server.config.ServerPaths;
import io.github.devpulse.server.config.StorageConfig;
import io.github.devpulse.server.config.WebConfig;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

class ServerConfigCommandTest {
    @TempDir Path home;
    private String oldHome;

    @BeforeEach
    void isolateServerState() {
        oldHome = System.getProperty("user.home");
        System.setProperty("user.home", home.toString());
    }

    @AfterEach
    void restoreHome() {
        System.setProperty("user.home", oldHome);
    }

    @Test
    void showDistinguishesTheRunningServerFromPersistedChanges() throws Exception {
        var file = home.resolve("config.conf");
        Files.writeString(file, "devpulse.run.max-jobs = 2\n");
        var config = AppConfig.load(file, null, null);
        var settings =
                new AppConfig(
                        new WebConfig(config.host(), 0),
                        new RunConfig(home, config.bash(), config.maxJobs()),
                        config.log(),
                        new StorageConfig(home.resolve("data"), home.resolve("runs")),
                        config.opencode(),
                        ServerPaths.defaults().state(),
                        config.file(),
                        config.sources());
        try (var running = ServerBootstrap.start(ServerContext.open(settings))) {
            var out = new StringWriter();
            var command = new CommandLine(new ServerConfigCommand());
            command.setOut(new PrintWriter(out));
            assertThat(command.execute("--config", file.toString(), "set", "run.max-jobs", "7"))
                    .isZero();
            assertThat(command.execute("--config", file.toString(), "show")).isZero();
            assertThat(out.toString()).contains("server.port = " + running.port());
            assertThat(out.toString())
                    .containsPattern(
                            "(?s)Effective server settings \\(boot "
                                    + running.bootId()
                                    + "\\).*run.max-jobs = 2.*next server start.*run.max-jobs = 7");
        }
    }

    @Test
    void setPersistsValidatedSettingsWithoutDiscardingOtherKeys(@TempDir Path directory)
            throws Exception {
        var file = directory.resolve("config.conf");
        Files.writeString(file, "devpulse { server { host = localhost }, log { level = debug } }");
        var command = new CommandLine(new ServerConfigCommand());

        assertThat(command.execute("set", "--config", file.toString(), "server.port", "14000"))
                .isZero();
        var config = AppConfig.load(file, null, null);
        assertThat(config.port()).isEqualTo(14000);
        assertThat(config.host()).isEqualTo("localhost");
        assertThat(config.logLevel()).isEqualTo("debug");
    }

    @Test
    void invalidSettingDoesNotReplaceExistingFile(@TempDir Path directory) throws Exception {
        var file = directory.resolve("config.conf");
        var original = "devpulse.server.port = 14000\n";
        Files.writeString(file, original);
        var command = new CommandLine(new ServerConfigCommand());
        command.setErr(new PrintWriter(new StringWriter()));

        assertThat(command.execute("--config", file.toString(), "set", "server.port", "0"))
                .isNotZero();
        assertThat(Files.readString(file)).isEqualTo(original);
        assertThat(command.execute("--config", file.toString(), "set", "unknown", "value"))
                .isNotZero();
        assertThat(Files.readString(file)).isEqualTo(original);
    }

    @Test
    void showAndValidateDescribeNextStartConfiguration(@TempDir Path directory) {
        var file = directory.resolve("missing.conf");
        var out = new StringWriter();
        var command = new CommandLine(new ServerConfigCommand());
        command.setOut(new PrintWriter(out));

        assertThat(command.execute("--config", file.toString(), "show")).isZero();
        assertThat(out.toString()).contains("next server start", "server.port = 12580");
        assertThat(command.execute("--config", file.toString(), "validate")).isZero();
    }

    @Test
    void storagePathsMustBeAbsolute(@TempDir Path directory) throws Exception {
        var file = directory.resolve("config.conf");
        var command = new CommandLine(new ServerConfigCommand());
        command.setErr(new PrintWriter(new StringWriter()));
        assertThat(command.execute("--config", file.toString(), "set", "storage.runs", "relative"))
                .isNotZero();
        assertThat(file).doesNotExist();
        var runs = directory.resolve("runs");
        assertThat(
                        command.execute(
                                "--config",
                                file.toString(),
                                "set",
                                "storage.runs",
                                runs.toString()))
                .isZero();
        assertThat(AppConfig.load(file, null, null).runs()).isEqualTo(runs);
    }

    @Test
    void backgroundJvmUsesTheSameStateHomeAsTheClient() {
        var config = AppConfig.load(null, null, null);
        assertThat(
                        new ServerCommand.Start()
                                .serverCommand(
                                        java.util.List.of("java", "-jar", "devpulse.jar"), config))
                .containsSubsequence("java", "-Duser.home=" + home, "-cp", "devpulse.jar")
                .endsWith("--config", config.file().toString());
    }
}
