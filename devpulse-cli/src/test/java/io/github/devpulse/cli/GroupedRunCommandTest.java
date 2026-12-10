package io.github.devpulse.cli;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.gson.JsonParser;
import io.github.devpulse.server.ServerBootstrap;
import io.github.devpulse.server.ServerContext;
import io.github.devpulse.server.config.ServerSettings;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

class GroupedRunCommandTest {
    @Test
    void registersOnlyTheGroupedRunAndDaemonCommands() {
        var root = new CommandLine(new DevPulseCLI());
        var groups = root.getSubcommands();
        assertThat(groups.keySet())
                .containsExactlyInAnyOrder("workflow", "run", "daemon", "server", "opencode");
        var run = groups.get("run").getSubcommands();
        assertThat(run.keySet())
                .containsExactlyInAnyOrder("start", "list", "show", "logs", "cancel", "retry");
        assertThat(run.get("start").getCommandSpec().findOption("--bash")).isNull();
        assertThat(groups.get("daemon").getSubcommands().keySet())
                .containsExactlyInAnyOrder("list", "stop");
        root.setErr(new PrintWriter(new StringWriter(), true));
        assertThat(root.execute("run", "start", "--dry-run")).isEqualTo(ExitCodes.USAGE);
    }

    @Test
    void detachReturnsOnlyIdWhileTheRunIsActive(@TempDir Path directory) throws Exception {
        var folder = Files.createDirectory(directory.resolve(".workflow"));
        Files.writeString(
                folder.resolve("dev.yaml"),
                "tasks:\n  - id: build\n    spec:\n      run: 'while :; do sleep 1; done'\n");
        var context = context(directory);
        try (var server = ServerBootstrap.start(context)) {
            var start =
                    execute(
                            new RunStartCommand(server.port()),
                            "dev",
                            "--workspace",
                            directory.toString(),
                            "--detach");
            assertThat(start.code()).isEqualTo(ExitCodes.OK);
            assertThat(start.err()).isEmpty();
            var run = context.store().runs(null, 10).getFirst();
            assertThat(start.out()).isEqualTo(run.id() + System.lineSeparator());
            assertThat(run.state()).isEqualTo("RUNNING");
            assertThat(execute(new RunCommand.Cancel(server.port()), run.id()).code())
                    .isEqualTo(ExitCodes.OK);
        }
    }

    @Test
    void previewsAndStartsRetryByIdWithoutAWorkspace(@TempDir Path directory) throws Exception {
        var folder = Files.createDirectory(directory.resolve(".workflow"));
        Files.writeString(
                folder.resolve("dev.yaml"),
                "tasks:\n  - id: build\n    spec:\n      run: 'test -f allow'\n");
        var context = context(directory);
        try (var server = ServerBootstrap.start(context)) {
            var port = server.port();
            var start =
                    execute(
                            new RunStartCommand(port),
                            "dev",
                            "--workspace",
                            directory.toString(),
                            "--format",
                            "json");
            assertThat(start.code()).isEqualTo(ExitCodes.TASK_FAILED);
            var parent = context.store().runs(null, 10).getFirst().id();
            var preview = execute(new RetryCommand(port), parent, "--dry-run", "--format", "json");
            assertThat(preview.code()).isEqualTo(ExitCodes.OK);
            assertThat(preview.json().getAsJsonArray("rerun").get(0).getAsString())
                    .isEqualTo("build");
            assertThat(context.store().runs(null, 10)).hasSize(1);

            Files.createFile(directory.resolve("allow"));
            var retry =
                    execute(
                            new RetryCommand(port),
                            parent,
                            "--from-scratch",
                            "--jobs",
                            "1",
                            "--format",
                            "json");
            assertThat(retry.code()).isEqualTo(ExitCodes.OK);
            var child = retry.json().get("runId").getAsString();
            assertThat(child).isNotEqualTo(parent);
            var deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            var run = context.store().run(child).orElseThrow();
            while ("RUNNING".equals(run.state()) && System.nanoTime() < deadline) {
                Thread.sleep(25);
                run = context.store().run(child).orElseThrow();
            }
            assertThat(run.state()).isEqualTo("SUCCESS");
            assertThat(run.parentRunId()).isEqualTo(parent);
            assertThat(run.parallelism()).isEqualTo(1);
        }
    }

    private static ServerContext context(Path directory) throws Exception {
        return ServerContext.open(
                new ServerSettings("127.0.0.1", 0, directory.resolve("server.json"), directory));
    }

    private record Outcome(int code, String out, String err) {
        com.google.gson.JsonObject json() {
            return JsonParser.parseString(out).getAsJsonObject();
        }
    }

    private static Outcome execute(Object command, String... args) {
        var out = new StringWriter();
        var err = new StringWriter();
        var cli = new CommandLine(command);
        cli.setOut(new PrintWriter(out, true));
        cli.setErr(new PrintWriter(err, true));
        return new Outcome(cli.execute(args), out.toString(), err.toString());
    }
}
