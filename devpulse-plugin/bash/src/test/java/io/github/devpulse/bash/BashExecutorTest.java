package io.github.devpulse.bash;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.PrintWriter;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BashExecutorTest {
    @TempDir Path directory;

    private BashResult run(String script, Duration timeout, List<String> outputs) throws Exception {
        try (var out = new PrintWriter(Writer.nullWriter());
                var log = new RecordingHistory(directory).openLog("test", false)) {
            var executor = new BashExecutor(BashShell.discover(), out);
            return executor.execute(
                    new BashExecutor.Request(
                            "test",
                            script,
                            directory,
                            Map.of("MSG", "done"),
                            timeout,
                            directory.resolve("out.env"),
                            outputs),
                    log);
        }
    }

    @Test
    void returnsSeparateStreamsAndActualExitCode() throws Exception {
        var result = run("printf \"$MSG\"; printf 'warning\\n' >&2; exit 7", null, List.of());
        assertThat(result.exitCode()).isEqualTo(7);
        assertThat(result.stdout()).isEqualTo("done");
        assertThat(result.stderr()).isEqualTo("warning\n");
        assertThat(Files.readString(directory.resolve("test.log"))).contains("done", "warning");
    }

    @Test
    void drainsBeyondTheCaptureLimitWithoutSplittingUtf8() throws Exception {
        var result =
                run(
                        "printf '%65535s' x; printf '\\342\\202\\254'; printf '%100000s' y >&2",
                        Duration.ofSeconds(10), List.of());
        assertThat(result.stdout()).hasSize(65535).endsWith("x");
        assertThat(result.stdoutTruncated()).isTrue();
        assertThat(result.stderr()).hasSize(65536);
        assertThat(result.stderrTruncated()).isTrue();
        assertThat(Files.readString(directory.resolve("test.log"))).contains("\u20ac", "y");
    }

    @Test
    void clearsPreviousOutputsAndEnforcesTimeout() throws Exception {
        Files.writeString(directory.resolve("out.env"), "key=stale\n");
        assertThatThrownBy(() -> run("true", null, List.of("key")))
                .isInstanceOf(TaskOutputs.Invalid.class);
        assertThatThrownBy(() -> run("sleep 30", Duration.ofMillis(100), List.of()))
                .isInstanceOf(TimeoutException.class);
    }
}
