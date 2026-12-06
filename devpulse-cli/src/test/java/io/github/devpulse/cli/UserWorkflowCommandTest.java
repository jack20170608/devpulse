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
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import picocli.CommandLine;

@ResourceLock(Resources.SYSTEM_PROPERTIES)
class UserWorkflowCommandTest {
    @Test
    void initializesAndRunsPersonalWorkflowInSelectedWorkspace(@TempDir Path temp)
            throws Exception {
        var oldHome = System.getProperty("user.home");
        try {
            System.setProperty("user.home", temp.resolve("home").toString());
            var workspace = Files.createDirectory(temp.resolve("workspace with spaces"));
            var workspaceMarker = UUID.randomUUID().toString();
            Files.writeString(workspace.resolve("workspace-marker.txt"), workspaceMarker);
            var init = command(new WorkflowCommand());
            assertThat(init.line().execute("create", "morning", "--source", "user")).isZero();
            var file = WorkflowFiles.userDirectory().resolve("morning.yaml");
            assertThat(Files.isRegularFile(file)).isTrue();
            assertThat(init.line().execute("create", "morning", "--source", "user")).isNotZero();
            var templateReview = command(new WorkflowCommand());
            assertThat(
                            templateReview
                                    .line()
                                    .execute(
                                            "validate",
                                            "morning",
                                            "--workspace",
                                            workspace.toString(),
                                            "--format",
                                            "json"))
                    .as(templateReview.err().toString())
                    .isZero();
            Files.writeString(
                    file,
                    "tasks:\n  - id: check\n    spec:\n"
                            + "      run: 'cat workspace-marker.txt > location.txt'\n");

            var review = command(new WorkflowCommand());
            assertThat(
                            review.line()
                                    .execute(
                                            "validate",
                                            "morning",
                                            "--workspace",
                                            workspace.toString(),
                                            "--format",
                                            "json"))
                    .isZero();
            var json = JsonParser.parseString(review.out().toString()).getAsJsonObject();
            assertThat(json.get("workflowPath").getAsString()).isEqualTo(file.toString());
            assertThat(json.get("workflowSource").getAsString()).isEqualTo("user");

            var settings = new ServerSettings("127.0.0.1", 0, temp.resolve("server.json"), temp);
            var context = ServerContext.open(settings);
            try (var server = ServerBootstrap.start(context)) {
                var run = command(new RunStartCommand(server.port()));
                assertThat(
                                run.line()
                                        .execute(
                                                "morning",
                                                "--workspace",
                                                workspace.toString(),
                                                "--format",
                                                "json"))
                        .as(run.err().toString())
                        .isZero();
                var result = JsonParser.parseString(run.out().toString()).getAsJsonObject();
                assertThat(result.get("workflowSource").getAsString()).isEqualTo("user");
                // Verify relative I/O in the workspace, not shell-specific path formatting.
                assertThat(Files.readString(workspace.resolve("location.txt")))
                        .isEqualTo(workspaceMarker);
                var record = context.store().runs(null, 10).getFirst();
                assertThat(record.workflowPath()).isEqualTo(file.toString());
            }
        } finally {
            System.setProperty("user.home", oldHome);
        }
    }

    private static Capture command(Object target) {
        var out = new StringWriter();
        var err = new StringWriter();
        var line = new CommandLine(target);
        line.setOut(new PrintWriter(out, true));
        line.setErr(new PrintWriter(err, true));
        return new Capture(line, out, err);
    }

    private record Capture(CommandLine line, StringWriter out, StringWriter err) {}
}
