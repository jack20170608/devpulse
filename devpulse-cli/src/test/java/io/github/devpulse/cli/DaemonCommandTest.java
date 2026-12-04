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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

class DaemonCommandTest {
    @Test
    void listsAndStopsOneRecordedInstanceByRunAndTask(@TempDir Path directory) throws Exception {
        var folder = Files.createDirectory(directory.resolve(".workflow"));
        Files.writeString(
                folder.resolve("dev.yaml"),
                """
                tasks:
                  - id: service
                    spec:
                      run: "while :; do sleep 1; done"
                      ready:
                        cmd: "true"
                        interval: 100ms
                """);
        var context =
                ServerContext.open(
                        new ServerSettings(
                                "127.0.0.1", 0, directory.resolve("server.json"), directory));
        try (var server = ServerBootstrap.start(context)) {
            var start = command(new RunStartCommand(server.port()), new StringWriter());
            try {
                assertThat(start.execute("dev", "--workspace", directory.toString()))
                        .isEqualTo(ExitCodes.OK);
                var id = context.store().runs(null, 10).getFirst().id();
                var out = new StringWriter();
                var list = command(new DaemonCommand.ListDaemons(server.port()), out);
                assertThat(list.execute("--run", id, "--format", "json")).isEqualTo(ExitCodes.OK);
                var listed = JsonParser.parseString(out.toString()).getAsJsonObject();
                assertThat(listed.get("runId").getAsString()).isEqualTo(id);
                var instance =
                        listed.getAsJsonObject("tasks")
                                .getAsJsonArray("service")
                                .get(0)
                                .getAsJsonObject()
                                .get("id")
                                .getAsString();
                var stop = command(new StopCommand(server.port()), new StringWriter());
                assertThat(stop.execute("--run", id, "--task", "service", "--instance", instance))
                        .isEqualTo(ExitCodes.OK);
                var record = context.store().daemons(id).values().iterator().next().getFirst();
                assertThat(record.instanceId()).isEqualTo(instance);
                assertThat(record.stoppedAt()).isNotNull();
            } finally {
                for (var run : context.store().runs(null, 10)) {
                    command(new StopCommand(server.port()), new StringWriter())
                            .execute("--run", run.id());
                }
            }
        }
    }

    private static CommandLine command(Object spec, StringWriter out) {
        return new CommandLine(spec).setOut(new PrintWriter(out, true));
    }
}
