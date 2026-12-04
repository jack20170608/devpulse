package io.github.devpulse.cli;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.server.ServerBootstrap;
import io.github.devpulse.server.ServerContext;
import io.github.devpulse.server.config.ServerSettings;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

class RemoteRunShutdownHookTest {
    @Test
    void followerJvmShutdownDoesNotCancelTheServerRun(@TempDir Path directory) throws Exception {
        var workflows = Files.createDirectory(directory.resolve(".workflow"));
        Files.writeString(
                workflows.resolve("dev.yaml"),
                """
                tasks:
                  - id: build
                    spec:
                      run: "echo started; while :; do :; done"
                """);
        var context =
                ServerContext.open(
                        new ServerSettings(
                                "127.0.0.1", 0, directory.resolve("server.json"), directory));
        try (var server = ServerBootstrap.start(context)) {
            var java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
            var process =
                    new ProcessBuilder(
                                    java,
                                    "-cp",
                                    System.getProperty("java.class.path"),
                                    Child.class.getName(),
                                    directory.toString(),
                                    Integer.toString(server.port()))
                            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                            .redirectError(ProcessBuilder.Redirect.DISCARD)
                            .start();
            try {
                var deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
                while (context.store().runs(null, 10).isEmpty()
                        && process.isAlive()
                        && System.nanoTime() < deadline) {
                    Thread.sleep(50);
                }
                assertThat(context.store().runs(null, 10)).hasSize(1);
                process.getOutputStream().write(1);
                process.getOutputStream().flush();
                assertThat(process.waitFor(15, TimeUnit.SECONDS)).isTrue();
                assertThat(process.exitValue()).isEqualTo(130);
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
            } finally {
                if (process.isAlive()) {
                    process.destroyForcibly();
                    process.waitFor(5, TimeUnit.SECONDS);
                }
            }
        }
    }

    public static final class Child {
        public static void main(String[] args) throws Exception {
            Thread.ofPlatform()
                    .start(() ->
                            new CommandLine(new RunStartCommand(Integer.parseInt(args[1])))
                                    .execute("dev", "--workspace", args[0]));
            System.in.read();
            System.exit(130);
        }
    }
}
