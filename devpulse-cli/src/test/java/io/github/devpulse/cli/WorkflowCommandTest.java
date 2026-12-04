package io.github.devpulse.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import picocli.CommandLine;

@ResourceLock(Resources.SYSTEM_PROPERTIES)
class WorkflowCommandTest {
    @TempDir Path workspace;

    @Test
    void createsAndValidatesOfflineWithoutClobberingEdits() throws Exception {
        assertThat(execute("--workspace", workspace.toString(), "create", "true").exitCode())
                .isEqualTo(ExitCodes.OK);
        var target = workspace.resolve(".workflow/true.yaml");
        var template = Files.readString(target);
        var validation =
                execute("validate", "true", "--workspace", workspace.toString(), "--plain");
        assertThat(validation.exitCode()).as(validation.err()).isEqualTo(ExitCodes.OK);
        assertThat(validation.out()).contains("2 tasks", "[build] <- [check]");

        Files.writeString(target, "# in-progress edits");
        assertThat(execute("create", "true", "--workspace", workspace.toString()).exitCode())
                .isNotZero();
        assertThat(Files.readString(target)).isEqualTo("# in-progress edits");
        assertThat(
                        execute("create", "true", "--workspace", workspace.toString(), "--force")
                                .exitCode())
                .isEqualTo(ExitCodes.OK);
        assertThat(Files.readString(target)).isEqualTo(template);
    }

    @Test
    void refusesToCreateUsingPathsOrLookupSources() {
        assertThat(execute("create", "../outside", "--workspace", workspace.toString()).exitCode())
                .isEqualTo(ExitCodes.USAGE);
        assertThat(
                        execute(
                                        "create",
                                        "build",
                                        "--workspace",
                                        workspace.toString(),
                                        "--source",
                                        "auto")
                                .exitCode())
                .isEqualTo(ExitCodes.USAGE);
        assertThat(workspace.resolve(".workflow")).doesNotExist();
    }

    @Test
    void listsSourcesAndShowsProjectBeforeUserOrAnExplicitPath() throws Exception {
        var oldHome = System.getProperty("user.home");
        try {
            System.setProperty("user.home", workspace.resolve("home").toString());
            var user = Files.createDirectories(WorkflowFiles.userDirectory());
            Files.writeString(user.resolve("build.yaml"), "# user");
            var project = Files.createDirectories(workspace.resolve(".workflow"));
            Files.writeString(project.resolve("build.yaml"), "# project");
            Files.writeString(workspace.resolve("custom"), "# incomplete YAML:\n[");

            var list = execute("list", "--workspace", workspace.toString());
            assertThat(list.exitCode()).isEqualTo(ExitCodes.OK);
            assertThat(list.out().lines()).containsExactly("build (project)", "build (user)");
            assertThat(
                            execute("list", "--source", "user", "--workspace", workspace.toString())
                                    .out()
                                    .lines())
                    .containsExactly("build (user)");
            assertThat(execute("show", "build", "--workspace", workspace.toString()).out())
                    .isEqualTo("# project");
            assertThat(
                            execute(
                                            "show",
                                            "build",
                                            "--source",
                                            "user",
                                            "--workspace",
                                            workspace.toString())
                                    .out())
                    .isEqualTo("# user");
            assertThat(
                            execute(
                                            "show",
                                            "custom",
                                            "--source",
                                            "path",
                                            "--workspace",
                                            workspace.toString())
                                    .out())
                    .isEqualTo("# incomplete YAML:\n[");

            Files.delete(project.resolve("build.yaml"));
            assertThat(execute("show", "build", "--workspace", workspace.toString()).out())
                    .isEqualTo("# user");
            assertThat(
                            execute(
                                            "show",
                                            "build",
                                            "--source",
                                            "project",
                                            "--workspace",
                                            workspace.toString())
                                    .exitCode())
                    .isEqualTo(ExitCodes.CONFIG_INVALID);
        } finally {
            System.setProperty("user.home", oldHome);
        }
    }

    private static Outcome execute(String... args) {
        var out = new StringWriter();
        var err = new StringWriter();
        var command =
                new CommandLine(new WorkflowCommand())
                        .setOut(new PrintWriter(out, true))
                        .setErr(new PrintWriter(err, true));
        return new Outcome(command.execute(args), out.toString(), err.toString());
    }

    private record Outcome(int exitCode, String out, String err) {}
}
