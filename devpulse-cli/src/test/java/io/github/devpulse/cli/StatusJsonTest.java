package io.github.devpulse.cli;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.gson.JsonParser;
import io.github.devpulse.bash.DaemonManager;
import io.github.devpulse.core.dag.DagDaemon;
import io.github.devpulse.execution.RunHistory;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class StatusJsonTest {
    private static final Instant START = Instant.parse("2026-11-20T00:00:00Z");

    private static RunHistory.TaskState task(
            String id,
            String name,
            RunHistory.State state,
            Integer exitCode,
            DagDaemon.Health health) {
        return new RunHistory.TaskState(
                id,
                name,
                List.of(),
                state,
                START,
                START.plusSeconds(2),
                exitCode,
                null,
                health,
                null,
                null,
                0,
                null,
                Map.of());
    }

    @Test
    void describesALogWithTruncationMetadata() {
        var json =
                JsonParser.parseString(
                                StatusJson.log(
                                        "build",
                                        "FAILED",
                                        "logs/x.log",
                                        List.of("a", "b"),
                                        9,
                                        20,
                                        true,
                                        null))
                        .getAsJsonObject();

        assertThat(json.get("view").getAsString()).isEqualTo("log");
        assertThat(json.get("task").getAsString()).isEqualTo("build");
        assertThat(json.getAsJsonArray("lines").size()).isEqualTo(2);
        assertThat(json.get("lineCount").getAsInt()).isEqualTo(2);
        assertThat(json.get("matchedLines").getAsLong()).isEqualTo(9);
        assertThat(json.get("totalLines").getAsLong()).isEqualTo(20);
        assertThat(json.get("truncated").getAsBoolean()).isTrue();
    }

    @Test
    void describesARunWithTasksAndDaemons() {
        var snapshot =
                new RunHistory.Snapshot(
                        "run-1",
                        "dev",
                        "workspace",
                        4,
                        99L,
                        START,
                        START,
                        START.plusSeconds(2),
                        RunHistory.State.SUCCESS,
                        List.of(
                                task("t1", "build", RunHistory.State.SUCCESS, 0, null),
                                task(
                                        "t2",
                                        "server",
                                        RunHistory.State.READY,
                                        null,
                                        DagDaemon.Health.READY)));
        var daemons =
                Map.of(
                        "t2",
                        List.of(
                                new DaemonManager.Instance(
                                        "inst-1",
                                        1,
                                        new DaemonManager.Observation("READY", 4242L, null))));

        var json =
                JsonParser.parseString(
                                StatusJson.run(snapshot, daemons, null, START.plusSeconds(3)))
                        .getAsJsonObject();
        var run = json.getAsJsonObject("run");

        assertThat(json.get("view").getAsString()).isEqualTo("run");
        assertThat(json.get("ok").getAsBoolean()).isTrue();
        assertThat(run.get("state").getAsString()).isEqualTo("SUCCESS");
        assertThat(run.get("durationMs").getAsLong()).isEqualTo(2000L);
        var tasks = run.getAsJsonArray("tasks");
        assertThat(tasks.size()).isEqualTo(2);
        var server = tasks.get(1).getAsJsonObject();
        assertThat(server.get("name").getAsString()).isEqualTo("server");
        assertThat(server.get("daemonHealth").getAsString()).isEqualTo("READY");
        var instances = server.getAsJsonArray("daemons");
        assertThat(instances.size()).isEqualTo(1);
        assertThat(instances.get(0).getAsJsonObject().get("pid").getAsLong()).isEqualTo(4242L);
    }

    @Test
    void reportsAnEstimatedRunningDurationAndWarning() {
        var snapshot =
                new RunHistory.Snapshot(
                        "run-2",
                        "dev",
                        "workspace",
                        2,
                        99L,
                        START,
                        START,
                        null,
                        RunHistory.State.RUNNING,
                        List.of());
        var warning = "recovered from an interrupted executor";

        var json =
                JsonParser.parseString(
                                StatusJson.list(
                                        List.of(new RunHistory.Observation(snapshot, warning)),
                                        START.plusSeconds(5)))
                        .getAsJsonObject();
        var run = json.getAsJsonArray("runs").get(0).getAsJsonObject();

        assertThat(run.get("durationMs").getAsLong()).isEqualTo(5000L);
        assertThat(run.get("running").getAsBoolean()).isTrue();
        assertThat(run.get("warning").getAsString()).isEqualTo(warning);
    }
}
