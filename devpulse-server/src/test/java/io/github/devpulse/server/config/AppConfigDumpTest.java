package io.github.devpulse.server.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AppConfigDumpTest {
    @Test
    void formatsEffectiveSettingsAndRedactsThePassword(@TempDir Path directory) throws Exception {
        var file = directory.resolve("server.conf");
        Files.writeString(file, "");
        var config =
                AppConfig.loadWithEnvironment(
                        file,
                        AppConfig.Overrides.none(),
                        Map.of("DEVPULSE_OPENCODE_PASSWORD", "secret-value"));

        var dump = config.dump();

        assertThat(dump)
                .contains("Effective server configuration")
                .contains("file: " + file)
                .contains("server.host")
                .contains("server.port")
                .contains("[default]")
                .contains("(set, redacted)")
                .contains("[environment (DEVPULSE_OPENCODE_PASSWORD)]")
                .doesNotContain("secret-value");
        assertThat(dump.indexOf("server.host")).isLessThan(dump.indexOf("server.port"));
    }
}
