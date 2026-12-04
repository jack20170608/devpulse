package io.github.devpulse.cli;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.gson.JsonParser;
import io.github.devpulse.execution.RunHistory;
import io.github.devpulse.server.ServerBootstrap;
import io.github.devpulse.server.ServerContext;
import io.github.devpulse.server.config.ServerSettings;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

/**
 * End-to-end coverage for the run-detail view.
 *
 * <p>The run is produced by the real {@link RunHistory} writer and then rendered by the real {@code
 * run} subcommands, so this test covers serialization, reading, and rendering as one path. A
 * hand-built {@code Snapshot} cannot catch a writer and reader that disagree about the record.
 */
class RunDetailEndToEndTest {
    @TempDir Path directory;

    private ServerContext context;
    private ServerBootstrap.Running server;

    @BeforeEach
    void startServer() throws Exception {
        context =
                ServerContext.open(
                        new ServerSettings(
                                "127.0.0.1", 0, directory.resolve("server.json"), directory));
        server = ServerBootstrap.start(context);
    }

    @AfterEach
    void stopServer() {
        server.close();
    }

    private record Outcome(int exitCode, String out, String err) {}

    private Outcome inspect(StatusCommand view, String... args) {
        var command = new CommandLine(view);
        var out = new StringWriter();
        var err = new StringWriter();
        command.setOut(new PrintWriter(out, true));
        command.setErr(new PrintWriter(err, true));
        return new Outcome(command.execute(args), out.toString(), err.toString());
    }

    @Test
    void rendersARunRecordedByTheRealWriter() throws IOException {
        var id = RunDetailFixture.recordRun(directory, context.store());

        var result = inspect(new StatusCommand.Show(server.port()), id, "--format", "json");

        assertThat(result.exitCode()).isEqualTo(ExitCodes.OK);
        var json = JsonParser.parseString(result.out()).getAsJsonObject();
        assertThat(json.get("view").getAsString()).isEqualTo("run");
        var run = json.getAsJsonObject("run");
        assertThat(run.get("id").getAsString()).isEqualTo(id);
        assertThat(run.get("target").getAsString()).isEqualTo("dev");
        assertThat(run.get("state").getAsString()).isEqualTo("SUCCESS");
        assertThat(run.get("parallelism").getAsInt()).isEqualTo(2);
        assertThat(run.get("durationMs").getAsLong()).isNotNegative();
        var tasks = run.getAsJsonArray("tasks");
        assertThat(tasks.size()).isEqualTo(2);
        var build = tasks.get(0).getAsJsonObject();
        assertThat(build.get("name").getAsString()).isEqualTo("build");
        assertThat(build.get("state").getAsString()).isEqualTo("SUCCESS");
        assertThat(build.get("exitCode").getAsInt()).isZero();
        assertThat(build.get("logPath").getAsString()).startsWith("logs/");
        var server = tasks.get(1).getAsJsonObject();
        assertThat(server.get("state").getAsString()).isEqualTo("READY");
        assertThat(server.get("daemonHealth").getAsString()).isEqualTo("READY");
        // The observation is stored on the instance, so the live section exists with it.
        assertThat(server.has("daemons")).isTrue();
    }

    @Test
    void listsTheRunWithItsRecordedState() throws IOException {
        var id = RunDetailFixture.recordRun(directory, context.store());

        var result = inspect(new StatusCommand.ListRuns(server.port()), "--format", "json");

        assertThat(result.exitCode()).isEqualTo(ExitCodes.OK);
        var runs = JsonParser.parseString(result.out()).getAsJsonObject().getAsJsonArray("runs");
        assertThat(runs.size()).isEqualTo(1);
        var run = runs.get(0).getAsJsonObject();
        assertThat(run.get("id").getAsString()).isEqualTo(id);
        assertThat(run.get("state").getAsString()).isEqualTo("SUCCESS");
        assertThat(run.get("durationMs").getAsLong()).isNotNegative();
    }

    @Test
    void readsTheTaskLogRecordedInsideTheRun() throws IOException {
        var id = RunDetailFixture.recordRun(directory, context.store());

        var result =
                inspect(
                        new StatusCommand.Logs(server.port()),
                        id,
                        "--task",
                        "build",
                        "--format",
                        "json");

        assertThat(result.exitCode()).isEqualTo(ExitCodes.OK);
        var json = JsonParser.parseString(result.out()).getAsJsonObject();
        assertThat(json.get("view").getAsString()).isEqualTo("log");
        assertThat(json.get("task").getAsString()).isEqualTo("build");
        assertThat(json.getAsJsonArray("lines").size()).isEqualTo(1);
        assertThat(json.getAsJsonArray("lines").get(0).getAsString()).isEqualTo("build finished");
    }

    @Test
    void streamsLogsLargerThanTheDashboardLimit() throws IOException {
        var id = RunDetailFixture.recordRun(directory, context.store());
        var task = context.store().tasks(id).getFirst();
        var text = "a".repeat(70000) + "\nlast line\n";
        java.nio.file.Files.writeString(
                context.settings().runs().resolve(id).resolve(task.logPath()), text);

        var result =
                inspect(
                        new StatusCommand.Logs(server.port()),
                        id,
                        "--task",
                        "build",
                        "--tail",
                        "0",
                        "--format",
                        "json");

        assertThat(result.exitCode()).isEqualTo(ExitCodes.OK);
        var lines = JsonParser.parseString(result.out()).getAsJsonObject().getAsJsonArray("lines");
        assertThat(lines.size()).isEqualTo(2);
        assertThat(lines.get(0).getAsString()).hasSize(70000);
        assertThat(lines.get(1).getAsString()).isEqualTo("last line");
    }

    @Test
    void rendersTheSameRunAsText() throws IOException {
        var id = RunDetailFixture.recordRun(directory, context.store());

        var result = inspect(new StatusCommand.Show(server.port()), id);

        assertThat(result.exitCode()).isEqualTo(ExitCodes.OK);
        assertThat(result.out()).contains("Run ID: " + id);
        assertThat(result.out()).contains("Recorded daemon health: READY");
    }
}
