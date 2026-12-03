package io.github.devpulse.bash;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class ProcessTreeTest {
    @Test
    void refusesAProcessThatStartedAfterTheListingWasRequested() {
        var process = ProcessHandle.current();
        var started = process.info().startInstant().orElseThrow();

        assertThatThrownBy(() -> ProcessTree.verifyListedIdentity(process, Instant.EPOCH))
                .isInstanceOf(IOException.class);
        assertThatCode(() -> ProcessTree.verifyListedIdentity(process, started.plusSeconds(1)))
                .doesNotThrowAnyException();
    }
}
