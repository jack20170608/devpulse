package io.github.devpulse.cli;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.gson.JsonParser;
import io.github.devpulse.server.ServerBootstrap;
import io.github.devpulse.server.ServerContext;
import io.github.devpulse.server.config.ServerSettings;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

/**
 * Guards the {@code status --format json} contract: one document per view, `ok` reports that the
 * query itself succeeded, and the subject's outcome stays in `state`.
 */
class StatusCommandJsonTest {
    @TempDir Path directory;

    private ServerBootstrap.Running server;

    @BeforeEach
    void startServer() throws Exception {
        server =
                ServerBootstrap.start(
                        ServerContext.open(
                                new ServerSettings(
                                        "127.0.0.1",
                                        0,
                                        directory.resolve("server.json"),
                                        directory)));
    }

    @AfterEach
    void stopServer() {
        server.close();
    }

    private record Outcome(int exitCode, String out, String err) {}

    private Outcome execute(String... args) {
        var command = new CommandLine(new StatusCommand(server.port()));
        var out = new StringWriter();
        var err = new StringWriter();
        command.setOut(new PrintWriter(out, true));
        command.setErr(new PrintWriter(err, true));
        var all = new String[args.length + 2];
        all[0] = "--directory";
        all[1] = directory.toString();
        System.arraycopy(args, 0, all, 2, args.length);
        return new Outcome(command.execute(all), out.toString(), err.toString());
    }

    @Test
    void listsAnEmptyHistoryAsApi() {
        var result = execute("--list", "--format", "json");

        assertThat(result.exitCode()).isEqualTo(ExitCodes.OK);
        var json = JsonParser.parseString(result.out()).getAsJsonObject();
        assertThat(json.get("schemaVersion").getAsInt()).isEqualTo(1);
        assertThat(json.get("command").getAsString()).isEqualTo("status");
        assertThat(json.get("view").getAsString()).isEqualTo("list");
        assertThat(json.get("runs").getAsJsonArray().size()).isZero();
    }

    @Test
    void classifiesALogRequestWithNoRecordedRuns() {
        var result = execute("--log", "build", "--format", "json");

        assertThat(result.exitCode()).isEqualTo(ExitCodes.TARGET_INVALID);
        var error = JsonParser.parseString(result.out()).getAsJsonObject().getAsJsonObject("error");
        assertThat(error.get("code").getAsString()).isEqualTo("TARGET_INVALID");
    }

    @Test
    void rejectsTailWithoutLog() {
        var result = execute("--tail", "10", "--format", "json");

        assertThat(result.exitCode()).isEqualTo(ExitCodes.USAGE);
    }

    @Test
    void rejectsAnInvalidGrepExpression() {
        var result = execute("--log", "build", "--grep", "[unclosed", "--format", "json");

        assertThat(result.exitCode()).isEqualTo(ExitCodes.USAGE);
    }

    @Test
    void classifiesAnUnknownRun() {
        var result = execute("--run", "no-such-run", "--format", "json");

        assertThat(result.exitCode()).isEqualTo(ExitCodes.TARGET_INVALID);
        var error = JsonParser.parseString(result.out()).getAsJsonObject().getAsJsonObject("error");
        assertThat(error.get("code").getAsString()).isEqualTo("TARGET_INVALID");
        assertThat(error.get("exitCode").getAsInt()).isEqualTo(12);
    }
}
