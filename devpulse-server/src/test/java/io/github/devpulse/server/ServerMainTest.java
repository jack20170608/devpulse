package io.github.devpulse.server;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Guards the daemon entry point's argument handling without starting a server. */
class ServerMainTest {
    @Test
    void helpExitsSuccessfully() {
        assertThat(ServerMain.run(new String[] {"--help"})).isZero();
    }

    @Test
    void unknownArgumentIsAUsageError() {
        assertThat(ServerMain.run(new String[] {"--unknown"})).isEqualTo(2);
    }

    @Test
    void aMissingOptionValueIsAUsageError() {
        assertThat(ServerMain.run(new String[] {"--config"})).isEqualTo(2);
    }

    @Test
    void explicitMissingConfigIsAUsageError(@TempDir Path directory) {
        assertThat(
                        ServerMain.run(
                                new String[] {"-c", directory.resolve("missing.conf").toString()}))
                .isEqualTo(2);
    }

    @Test
    void parsesTheOnlyConfigurationOption() {
        var parsed = ServerArguments.parse(new String[] {"-c", "server.conf"});

        assertThat(parsed.configFile()).isEqualTo(Path.of("server.conf"));
        assertThat(parsed.help()).isFalse();
    }
}
