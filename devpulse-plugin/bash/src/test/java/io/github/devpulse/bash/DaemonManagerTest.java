package io.github.devpulse.bash;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import io.github.devpulse.core.dag.DagDaemon.Health;
import io.github.devpulse.storage.model.DaemonRecord;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Pins the readiness state machine behind {@code DaemonManager.check()} without spawning a real
 * process, so reordering these outcomes is caught by a test instead of by a broken workflow.
 */
class DaemonManagerTest {
    @Test
    void doesNotAssumeAnUnverifiedLiveProcessHasExited() {
        var record =
                new DaemonRecord(
                        "run",
                        "task",
                        "instance",
                        1,
                        "service",
                        "bash",
                        ProcessHandle.current().pid(),
                        null,
                        "true",
                        null,
                        0,
                        0,
                        0,
                        0,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null);
        assertThat(DaemonManager.mayBeRunning(record)).isTrue();
    }

    @Test
    void daemonRequiresARecordedRun(@TempDir Path directory) {
        var manager = new DaemonManager(new BashShell(directory.resolve("bash")), directory);
        var task =
                new BashTaskDefinition(
                        "service",
                        "true",
                        List.of(),
                        new BashTaskDefinition.Daemon("true", null, Duration.ofSeconds(1)));
        assertThatThrownBy(() -> manager.start(task))
                .hasMessageContaining("requires a recorded run");
        assertThat(Files.exists(directory.resolve(".devpulse"))).isFalse();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("decisions")
    void decidesHealthAfterReadinessCheck(
            String description,
            boolean alive,
            int checkCode,
            boolean alreadyReady,
            Health expected) {
        assertThat(DaemonManager.healthAfterCheck(alive, checkCode, alreadyReady))
                .isEqualTo(expected);
    }

    static Stream<Arguments> decisions() {
        return Stream.of(
                arguments("died during the readiness check", false, 0, false, Health.EXITED),
                arguments("died after becoming ready", false, 0, true, Health.EXITED),
                arguments("died with a failing check", false, 1, false, Health.EXITED),
                arguments("readiness check passed", true, 0, false, Health.READY),
                arguments("readiness check passed again", true, 0, true, Health.READY),
                arguments("still starting", true, 1, false, Health.STARTING),
                arguments("was ready, now failing", true, 1, true, Health.UNAVAILABLE));
    }
}
