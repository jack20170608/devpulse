package io.github.devpulse.cli;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.server.config.AppConfig;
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
    void isolateHome() {
        oldHome = System.getProperty("user.home");
        System.setProperty("user.home", home.toString());
    }

    @AfterEach
    void restoreHome() {
        System.setProperty("user.home", oldHome);
    }

    @Test
    void setPersistsValidatedSettingsWithoutDiscardingOtherKeys() throws Exception {
        var file = home.resolve("server.conf");
        Files.writeString(file, "devpulse { server { host = localhost }, log { level = debug } }");
        var command = new CommandLine(new ServerConfigCommand());

        assertThat(command.execute("set", "server.port", "14000", file.toString())).isZero();

        var config = AppConfig.load(file, null, null);
        assertThat(config.port()).isEqualTo(14000);
        assertThat(config.host()).isEqualTo("localhost");
        assertThat(config.logLevel()).isEqualTo("debug");
    }

    @Test
    void invalidSettingDoesNotReplaceExistingFile() throws Exception {
        var file = home.resolve("server.conf");
        var original = "devpulse.server.port = 14000\n";
        Files.writeString(file, original);
        var command = new CommandLine(new ServerConfigCommand());
        command.setErr(new PrintWriter(new StringWriter()));

        assertThat(command.execute("set", "server.port", "0", file.toString())).isNotZero();
        assertThat(Files.readString(file)).isEqualTo(original);
        assertThat(command.execute("set", "unknown", "value", file.toString())).isNotZero();
        assertThat(Files.readString(file)).isEqualTo(original);
    }

    @Test
    void showAllDisplaysDefaultsAndValidateChecksTheTarget() throws Exception {
        var file = home.resolve("server.conf");
        Files.writeString(file, "devpulse.run.max-jobs = 2\n");
        var out = new StringWriter();
        var command = new CommandLine(new ServerConfigCommand());
        command.setOut(new PrintWriter(out));

        assertThat(command.execute("show", "--all", file.toString())).isZero();
        assertThat(out.toString())
                .contains("Configuration: " + file)
                .contains("run.max-jobs = 2")
                .contains("server.port = 18080")
                .contains("log.level = info");

        out.getBuffer().setLength(0);
        assertThat(command.execute("show", file.toString())).isZero();
        assertThat(out.toString())
                .contains("run.max-jobs = 2")
                .doesNotContain("server.port = 18080");

        assertThat(command.execute("validate", file.toString())).isZero();
    }

    @Test
    void unsetRemovesOnlyTheRequestedKey() throws Exception {
        var file = home.resolve("server.conf");
        Files.writeString(file, "devpulse { server { port = 14000 }, log { level = debug } }");
        var command = new CommandLine(new ServerConfigCommand());

        assertThat(command.execute("unset", "server.port", file.toString())).isZero();

        var config = AppConfig.load(file, null, null);
        assertThat(config.port()).isEqualTo(18080);
        assertThat(config.logLevel()).isEqualTo("debug");
        assertThat(command.execute("unset", "server.port", file.toString())).isZero();
    }

    @Test
    void globalFlagTargetsTheHomeConfiguration() throws Exception {
        var command = new CommandLine(new ServerConfigCommand());

        assertThat(command.execute("-g", "set", "server.port", "14001")).isZero();
        var global = home.resolve(".devpulse/server.conf");
        assertThat(global).isRegularFile();
        assertThat(AppConfig.load(global, null, null).port()).isEqualTo(14001);
        assertThat(command.execute("-g", "unset", "server.port")).isZero();
    }

    @Test
    void targetAndGlobalAreMutuallyExclusive() {
        var command = new CommandLine(new ServerConfigCommand());
        command.setErr(new PrintWriter(new StringWriter()));
        assertThat(command.execute("set", "server.port", "14000", "custom.conf", "-g")).isNotZero();
    }

    @Test
    void storagePathsMustBeAbsolute() throws Exception {
        var file = home.resolve("server.conf");
        var command = new CommandLine(new ServerConfigCommand());
        command.setErr(new PrintWriter(new StringWriter()));

        assertThat(command.execute("set", "storage.runs", "relative", file.toString())).isNotZero();
        assertThat(file).doesNotExist();
        var runs = home.resolve("runs");
        assertThat(command.execute("set", "storage.runs", runs.toString(), file.toString()))
                .isZero();
        assertThat(AppConfig.load(file, null, null).runs()).isEqualTo(runs);
    }

    @Test
    void backgroundJvmUsesTheSameConfigurationTargetAsTheClient() {
        var config = AppConfig.load(null, null, null);
        assertThat(
                        new ServerCommand.Start()
                                .serverCommand(
                                        java.util.List.of("java", "-jar", "devpulse.jar"), config))
                .containsSubsequence("java", "-Duser.home=" + home, "-cp", "devpulse.jar")
                .doesNotContain("--config");
    }
}
