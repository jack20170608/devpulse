package io.github.devpulse.cli;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

class CommandPlanJsonTest {
    @TempDir Path directory;

    @Test
    void previewsCommandSourceAndCommandLikeShellTasks() throws IOException {
        var workflows = Files.createDirectories(directory.resolve(".workflow"));
        Files.writeString(
                workflows.resolve("cmd.yaml"),
                """
                tasks:
                  - id: run
                    command: ["printf", "%s", "hi"]
                """);
        var out = new StringWriter();
        var command = new CommandLine(new RunStartCommand());
        command.setOut(new PrintWriter(out, true));
        assertThat(
                        command.execute(
                                "--workspace",
                                directory.toString(),
                                "cmd",
                                "--dry-run",
                                "--format",
                                "json"))
                .isZero();

        var task =
                JsonParser.parseString(out.toString())
                        .getAsJsonObject()
                        .getAsJsonArray("tasks")
                        .get(0)
                        .getAsJsonObject();
        assertThat(task.get("action").getAsString()).isEqualTo("command");
        assertThat(task.get("source").getAsString()).isEqualTo("printf %s hi");
        assertThat(task.get("command").getAsString()).isEqualTo("printf %s hi");
    }
}
