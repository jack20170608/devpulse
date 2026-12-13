package io.github.devpulse.server.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AppConfigEnvironmentSubstitutionTest {
    @Test
    void resolvesOptionalEnvironmentSubstitutionInConfigurationFile(@TempDir Path directory)
            throws Exception {
        var file = directory.resolve("config.conf");
        Files.writeString(file, "devpulse.opencode.password = ${?OPENCODE_PASSWORD}\n");

        var config =
                AppConfig.loadWithEnvironment(
                        file,
                        AppConfig.Overrides.none(),
                        Map.of("OPENCODE_PASSWORD", "from-file-env", "=EXITCODE", "0"));

        assertThat(config.opencode().password()).isEqualTo("from-file-env");
    }

    @Test
    void leavesOptionalSubstitutionUnsetWhenEnvironmentVariableIsMissing(@TempDir Path directory)
            throws Exception {
        var file = directory.resolve("config.conf");
        Files.writeString(file, "devpulse.opencode.password = ${?OPENCODE_PASSWORD}\n");

        var config =
                AppConfig.loadWithEnvironment(
                        file, AppConfig.Overrides.none(), Map.of("=EXITCODE", "0"));

        assertThat(config.opencode().password()).isNull();
    }
}
