package io.github.devpulse.server;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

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
    void aNonNumericPortIsAUsageError() {
        assertThat(ServerMain.run(new String[] {"--port", "nope"})).isEqualTo(2);
    }

    @Test
    void aMissingOptionValueIsAUsageError() {
        assertThat(ServerMain.run(new String[] {"--config"})).isEqualTo(2);
    }
}
