package io.github.devpulse.server.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Guards the three layers: defaults, one configuration file, and command-line overrides. */
class AppConfigTest {
    @TempDir Path directory;

    @Test
    void missingFileFallsBackToDefaults() {
        var config = AppConfig.load(directory.resolve("absent.conf"), null, null);

        assertThat(config.host()).isEqualTo("127.0.0.1");
        assertThat(config.port()).isEqualTo(18080);
        assertThat(config.values()).doesNotContainKey("workflows.dir");
        assertThat(config.sources()).doesNotContainKey("workflows.dir");
        assertThat(config.runDirectory()).hasToString(".");
        assertThat(config.logLevel()).isEqualTo("info");
        assertThat(config.opencode().password()).isNull();
        assertThat(config.sources().get("server.port")).isEqualTo("default");
    }

    @Test
    void fileOverridesOnlyTheKeysItMentions() throws Exception {
        var file = directory.resolve("config.conf");
        Files.writeString(file, "devpulse { server { port = 13000 }, log { level = \"debug\" } }");

        var config = AppConfig.load(file, null, null);

        assertThat(config.port()).isEqualTo(13000);
        assertThat(config.logLevel()).isEqualTo("debug");
        assertThat(config.host()).isEqualTo("127.0.0.1");
        assertThat(config.sources().get("server.port")).isEqualTo(file.toString());
        assertThat(config.sources().get("server.host")).isEqualTo("default");
    }

    @Test
    void commandLineWinsOverTheFile() throws Exception {
        var file = directory.resolve("config.conf");
        Files.writeString(file, "devpulse { server { port = 13000 } }");

        var config = AppConfig.load(file, 14000, Path.of("sub"));

        assertThat(config.port()).isEqualTo(14000);
        assertThat(config.runDirectory()).hasToString("sub");
        assertThat(config.sources().get("server.port")).isEqualTo("command line");
        assertThat(config.sources().get("run.directory")).isEqualTo("command line");
    }

    @Test
    void malformedFileIsAnErrorRatherThanASilentFallback() throws Exception {
        var file = directory.resolve("broken.conf");
        Files.writeString(file, "devpulse { server { port = ");

        assertThatThrownBy(() -> AppConfig.load(file, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cannot read configuration");
    }

    @Test
    void rejectsANonLoopbackHost() throws Exception {
        var file = directory.resolve("public.conf");
        Files.writeString(file, "devpulse { server { host = \"0.0.0.0\" } }");

        assertThatThrownBy(() -> AppConfig.load(file, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("loopback");
    }

    @Test
    void environmentOverridesBuiltInDefaults() {
        var env =
                java.util.Map.of(
                        "DEVPULSE_SERVER_HOST", "localhost",
                        "DEVPULSE_SERVER_PORT", "14001",
                        "DEVPULSE_RUN_MAX_JOBS", "7",
                        "DEVPULSE_OPENCODE_MODE", "bridge",
                        "DEVPULSE_OPENCODE_PASSWORD", "from-env");

        var config =
                AppConfig.loadWithEnvironment(
                        directory.resolve("missing.conf"), AppConfig.Overrides.none(), env);

        assertThat(config.host()).isEqualTo("localhost");
        assertThat(config.port()).isEqualTo(14001);
        assertThat(config.maxJobs()).isEqualTo(7);
        assertThat(config.opencode().mode())
                .isEqualTo(io.github.devpulse.server.opencode.OpencodeConfig.Mode.BRIDGE);
        assertThat(config.opencode().password()).isEqualTo("from-env");
        assertThat(config.sources().get("server.port"))
                .isEqualTo("environment (DEVPULSE_SERVER_PORT)");
    }

    @Test
    void fileOverridesEnvironment() throws Exception {
        var file = directory.resolve("config.conf");
        Files.writeString(file, "devpulse { server { port = 13000 }, run { max-jobs = 2 } }");
        var env =
                java.util.Map.of(
                        "DEVPULSE_SERVER_PORT", "14000",
                        "DEVPULSE_RUN_MAX_JOBS", "9");

        var config = AppConfig.loadWithEnvironment(file, AppConfig.Overrides.none(), env);

        assertThat(config.port()).isEqualTo(13000);
        assertThat(config.maxJobs()).isEqualTo(2);
        assertThat(config.sources().get("server.port")).isEqualTo(file.toString());
        assertThat(config.sources().get("run.max-jobs")).isEqualTo(file.toString());
    }

    @Test
    void commandLineOverridesFileAndEnvironment() throws Exception {
        var file = directory.resolve("config.conf");
        Files.writeString(file, "devpulse { server { port = 13000 } }");
        var env = java.util.Map.of("DEVPULSE_SERVER_PORT", "14000");
        var overrides =
                new AppConfig.Overrides(
                        null,
                        15000,
                        Path.of("workspace"),
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null);

        var config = AppConfig.loadWithEnvironment(file, overrides, env);

        assertThat(config.port()).isEqualTo(15000);
        assertThat(config.runDirectory()).hasToString("workspace");
        assertThat(config.sources().get("server.port")).isEqualTo("command line");
        assertThat(config.sources().get("run.directory")).isEqualTo("command line");
    }

    @Test
    void opencodeSettingsLoadFromTheFile() throws Exception {
        var file = directory.resolve("config.conf");
        Files.writeString(
                file,
                """
                devpulse {
                  opencode {
                    mode = bridge
                    url = "https://opencode.example.test:4096"
                    bridge-root = %s
                  }
                }
                """
                        .formatted(
                                com.typesafe.config.ConfigUtil.quoteString(
                                        directory.resolve("bridge").toString())));

        var config = AppConfig.load(file, null, null);

        assertThat(config.opencode().mode())
                .isEqualTo(io.github.devpulse.server.opencode.OpencodeConfig.Mode.BRIDGE);
        assertThat(config.opencode().url().toString())
                .isEqualTo("https://opencode.example.test:4096");
        assertThat(config.opencode().bridgeRoot())
                .isEqualTo(directory.resolve("bridge").toAbsolutePath().normalize());
        assertThat(config.sources().get("opencode.mode")).isEqualTo(file.toString());
    }

    @Test
    void explicitMissingFileIsAnError() {
        var file = directory.resolve("missing.conf");
        assertThatThrownBy(() -> AppConfig.loadExplicit(file, AppConfig.Overrides.none()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("does not exist");
    }

    @Test
    void browserAuthComesFromTheFileOrEnvironment() throws Exception {
        var file = directory.resolve("server.conf");
        Files.writeString(file, "devpulse.server.browser-auth = false\n");
        assertThat(AppConfig.load(file, null, null).web().browserAuth()).isFalse();

        var env = java.util.Map.of("DEVPULSE_SERVER_BROWSER_AUTH", "false");
        var config =
                AppConfig.loadWithEnvironment(
                        directory.resolve("missing.conf"), AppConfig.Overrides.none(), env);
        assertThat(config.web().browserAuth()).isFalse();
    }
}
