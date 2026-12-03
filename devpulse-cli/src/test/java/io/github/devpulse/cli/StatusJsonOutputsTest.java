package io.github.devpulse.cli;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.gson.JsonParser;
import io.github.devpulse.execution.RunHistory;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** A task's outputs and attempt count appear in status JSON only when there is something to say. */
class StatusJsonOutputsTest {
    private static final Instant START = Instant.parse("2026-12-03T00:00:00Z");

    private static RunHistory.TaskState task(
            String name, int attempts, Map<String, String> outputs) {
        return new RunHistory.TaskState(
                name + "-id",
                name,
                List.of(),
                RunHistory.State.SUCCESS,
                START,
                START.plusSeconds(1),
                0,
                null,
                null,
                null,
                null,
                attempts,
                null,
                outputs);
    }

    @Test
    void reportsOutputsAndAttempts() {
        var snapshot =
                new RunHistory.Snapshot(
                        "run-1",
                        "dev",
                        "workspace",
                        1,
                        1L,
                        START,
                        START,
                        START.plusSeconds(2),
                        RunHistory.State.SUCCESS,
                        List.of(
                                task("scan", 2, Map.of("scan_id", "42")),
                                task("plain", 0, Map.of())));

        var tasks =
                JsonParser.parseString(
                                StatusJson.run(snapshot, Map.of(), null, START.plusSeconds(3)))
                        .getAsJsonObject()
                        .getAsJsonObject("run")
                        .getAsJsonArray("tasks");
        var scan = tasks.get(0).getAsJsonObject();
        var plain = tasks.get(1).getAsJsonObject();

        assertThat(scan.get("attempts").getAsInt()).isEqualTo(2);
        assertThat(scan.getAsJsonObject("outputs").get("scan_id").getAsString()).isEqualTo("42");
        assertThat(plain.has("attempts")).isFalse();
        assertThat(plain.has("outputs")).isFalse();
    }
}
