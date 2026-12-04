package io.github.devpulse.cli;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.server.ServerBootstrap;
import io.github.devpulse.server.ServerContext;
import io.github.devpulse.server.config.ServerSettings;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

class RemoteRunChildProcessTest {
    @Test
    void explicitlyCancellingTheRunTerminatesTheShellChild(@TempDir Path directory)
            throws Exception {
        var workflows = Files.createDirectory(directory.resolve(".workflow"));
        Files.writeString(
                workflows.resolve("dev.yaml"),
                """
                tasks:
                  - id: build
                    spec:
                      run: >-
                        sleep 60 & child=$!;
                        if ps -W >/dev/null 2>&1; then
                          ps -W | awk -v child="$child" '$1 == child { print "child:" $4 }';
                        else echo "child:$child"; fi;
                        wait "$child"
                """);
        var context =
                ServerContext.open(
                        new ServerSettings(
                                "127.0.0.1", 0, directory.resolve("server.json"), directory));
        ProcessHandle child = null;
        Instant childStarted = null;
        var thread = new AtomicReference<Thread>();
        try (var server = ServerBootstrap.start(context);
                var executor = Executors.newSingleThreadExecutor()) {
            try {
                var result =
                        executor.submit(() -> {
                            thread.set(Thread.currentThread());
                            var command = new CommandLine(new RunStartCommand(server.port()));
                            command.setOut(new PrintWriter(new StringWriter(), true));
                            command.setErr(new PrintWriter(new StringWriter(), true));
                            return command.execute("dev", "--workspace", directory.toString());
                        });
                var deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
                String log = "";
                while (System.nanoTime() < deadline) {
                    var runs = context.store().runs(null, 1);
                    if (!runs.isEmpty()) {
                        var tasks = context.store().tasks(runs.getFirst().id());
                        if (!tasks.isEmpty()) {
                            var path =
                                    context.settings()
                                            .runs()
                                            .resolve(runs.getFirst().id())
                                            .resolve(tasks.getFirst().logPath());
                            if (Files.exists(path)) {
                                log = Files.readString(path);
                                if (log.contains("child:")) {
                                    break;
                                }
                            }
                        }
                    }
                    Thread.sleep(50);
                }
                assertThat(log).contains("child:");
                var pid = Long.parseLong(log.substring(log.indexOf("child:") + 6).trim());
                child = ProcessHandle.of(pid).orElseThrow();
                assertThat(child.info().command().orElseThrow()).containsIgnoringCase("sleep");
                childStarted = child.info().startInstant().orElseThrow();
                assertThat(child.isAlive()).isTrue();
                thread.get().interrupt();
                assertThat(result.get(15, TimeUnit.SECONDS)).isEqualTo(ExitCodes.INTERRUPTED);
                assertThat(child.isAlive()).isTrue();
                var id = context.store().runs(null, 1).getFirst().id();
                assertThat(new CommandLine(new RunCommand.Cancel(server.port())).execute(id))
                        .isEqualTo(ExitCodes.OK);
                while (child.isAlive() && System.nanoTime() < deadline) {
                    Thread.sleep(50);
                }
                assertThat(child.isAlive()).isFalse();
            } finally {
                if (thread.get() != null) {
                    thread.get().interrupt();
                }
                if (child != null
                        && child.isAlive()
                        && child.info().startInstant().filter(childStarted::equals).isPresent()) {
                    child.destroyForcibly();
                    child.onExit().get(5, TimeUnit.SECONDS);
                }
            }
        }
    }
}
