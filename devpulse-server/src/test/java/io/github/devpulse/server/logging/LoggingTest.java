package io.github.devpulse.server.logging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.qos.logback.classic.Level;
import org.junit.jupiter.api.Test;

/** Guards the mapping from the configuration value to a logback level. */
class LoggingTest {
    @Test
    void mapsEveryConfiguredLevel() {
        assertThat(Logging.level("trace")).isEqualTo(Level.TRACE);
        assertThat(Logging.level("debug")).isEqualTo(Level.DEBUG);
        assertThat(Logging.level("info")).isEqualTo(Level.INFO);
        assertThat(Logging.level("warn")).isEqualTo(Level.WARN);
        assertThat(Logging.level("error")).isEqualTo(Level.ERROR);
    }

    @Test
    void rejectsAnUnknownLevel() {
        assertThatThrownBy(() -> Logging.level("verbose"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("verbose");
    }
}
