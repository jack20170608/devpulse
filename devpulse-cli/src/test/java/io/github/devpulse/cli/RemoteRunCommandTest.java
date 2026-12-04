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
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

class RemoteRunCommandTest {
    @Test
    void runsAndReportsCentralResults(@TempDir Path directory) throws Exception {
        write(directory, "echo hello");
        var context = context(directory);
        try (var server = ServerBootstrap.start(context)) {
            var result = run(directory, server.port(), false);
            assertThat(result.code()).isEqualTo(ExitCodes.OK);
            assertThat(result.out()).contains("Run ID:").contains("hello").contains("1 succeeded");
            assertThat(context.store().runs(null, 10)).hasSize(1);
            assertThat(Files.exists(directory.resolve(".devpulse").resolve("state.mv.db")))
                    .isFalse();
        }
    }

    @Test
    void returnsFailureAsOneJsonDocument(@TempDir Path directory) throws Exception {
        write(directory, "exit 7");
        try (var server = ServerBootstrap.start(context(directory))) {
            var result = run(directory, server.port(), true);
            assertThat(result.code()).isEqualTo(ExitCodes.TASK_FAILED);
            var json = JsonParser.parseString(result.out()).getAsJsonObject();
            assertThat(json.get("state").getAsString()).isEqualTo("FAILED");
            assertThat(json.get("failed").getAsInt()).isEqualTo(1);
        }
    }

    @Test
    void reportsUnavailableServerWithoutRunningLocally(@TempDir Path directory) throws Exception {
        write(directory, "echo should-not-run");
        int port;
        try (var server = ServerBootstrap.start(context(directory))) {
            port = server.port();
        }
        var result = run(directory, port, false);
        assertThat(result.code()).isEqualTo(ExitCodes.INFRASTRUCTURE);
        assertThat(result.err()).contains("Server not running");
        assertThat(Files.exists(directory.resolve(".devpulse"))).isFalse();
    }

    @Test
    void preservesDaemonReadinessExitCode(@TempDir Path directory) throws Exception {
        var workflows = Files.createDirectory(directory.resolve(".workflow"));
        Files.writeString(
                workflows.resolve("dev.yaml"),
                """
                tasks:
                  - id: service
                    spec:
                      run: "while :; do :; done"
                      ready:
                        cmd: "false"
                        interval: 100ms
                        timeout: 500ms
                """);
        var context = context(directory);
        try (var server = ServerBootstrap.start(context)) {
            try {
                var result = run(directory, server.port(), true);
                assertThat(result.code()).isEqualTo(ExitCodes.DAEMON_NOT_READY);
            } finally {
                for (var run : context.store().runs(null, 10)) {
                    var path = context.settings().runs().resolve(run.id());
                    for (var entry : context.store().daemons(run.id()).entrySet()) {
                        io.github.devpulse.bash.DaemonManager.stop(
                                context.store(), path, entry.getKey());
                    }
                }
            }
        }
    }

    @Test
    void interruptionLeavesTheServerRunActiveUntilCancelled(@TempDir Path directory)
            throws Exception {
        write(directory, "echo started; while :; do :; done");
        var context = context(directory);
        try (var server = ServerBootstrap.start(context);
                var executor = Executors.newSingleThreadExecutor()) {
            var thread = new AtomicReference<Thread>();
            var future =
                    executor.submit(() -> {
                        thread.set(Thread.currentThread());
                        return run(directory, server.port(), false);
                    });
            var deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
            while (context.store().runs(null, 10).isEmpty() && System.nanoTime() < deadline) {
                Thread.sleep(50);
            }
            assertThat(context.store().runs(null, 10)).hasSize(1);
            thread.get().interrupt();
            assertThat(future.get(15, TimeUnit.SECONDS).code()).isEqualTo(ExitCodes.INTERRUPTED);
            var run = context.store().runs(null, 10).getFirst();
            assertThat(run.state()).isEqualTo("RUNNING");
            assertThat(new CommandLine(new RunCommand.Cancel(server.port())).execute(run.id()))
                    .isEqualTo(ExitCodes.OK);
            String state;
            do {
                state = context.store().runs(null, 10).getFirst().state();
                if ("RUNNING".equals(state)) {
                    Thread.sleep(50);
                }
            } while ("RUNNING".equals(state) && System.nanoTime() < deadline);
            assertThat(state).isEqualTo("CANCELLED");
        }
    }

    private static void write(Path directory, String command) throws Exception {
        var workflows = Files.createDirectory(directory.resolve(".workflow"));
        Files.writeString(
                workflows.resolve("dev.yaml"),
                "tasks:\n  - id: build\n    spec:\n      run: '" + command + "'\n");
    }

    private static ServerContext context(Path directory) throws Exception {
        return ServerContext.open(
                new ServerSettings("127.0.0.1", 0, directory.resolve("server.json"), directory));
    }

    private record Outcome(int code, String out, String err) {}

    private static Outcome run(Path directory, int port, boolean json) {
        var command = new CommandLine(new RunStartCommand(port));
        var out = new StringWriter();
        var err = new StringWriter();
        command.setOut(new PrintWriter(out, true));
        command.setErr(new PrintWriter(err, true));
        var args =
                json
                        ? new String[] {
                            "dev", "--workspace", directory.toString(), "--format", "json"
                        }
                        : new String[] {"dev", "--workspace", directory.toString()};
        return new Outcome(command.execute(args), out.toString(), err.toString());
    }
}
