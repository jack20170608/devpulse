package io.github.devpulse.execution;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.bash.BashShell;
import io.github.devpulse.core.dag.DagRun;
import io.github.devpulse.execution.workflow.WorkflowConfiguration;
import io.github.devpulse.execution.workflow.WorkflowPlan;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class WorkflowShowcaseTest {
    private final Path workspace = Path.of("..").toAbsolutePath().normalize();

    @AfterEach
    void cleanArtifacts() throws Exception {
        var artifact = workspace.resolve(".devpulse/showcase");
        if (!Files.exists(artifact)) return;
        try (var paths = Files.walk(artifact)) {
            paths.sorted(Comparator.reverseOrder())
                    .forEach(path -> {
                        try {
                            Files.deleteIfExists(path);
                        } catch (java.io.IOException ignored) {
                        }
                    });
        }
    }

    @Test
    void showcaseRunsThroughAllDocumentedFeatures() throws Exception {
        var file = workspace.resolve(".workflow/showcase.yaml");
        var plan = WorkflowConfiguration.load(workspace, file).plan();
        var console = new java.io.StringWriter();
        var run =
                RunService.newRun(
                                plan,
                                BashShell.discover(),
                                workspace,
                                new PrintWriter(console),
                                null,
                                2,
                                event -> {})
                        .execute();
        assertThat(run.state())
                .withFailMessage(console.toString() + "\n" + run.tasks())
                .isEqualTo(DagRun.RunState.SUCCESS);
        assertThat(run.task(WorkflowPlan.key("after-end")).state())
                .isEqualTo(DagRun.NodeState.SKIPPED);
        assertThat(run.result(WorkflowPlan.key("secret-demo")).stdout()).isEmpty();
        assertThat(Files.readString(workspace.resolve(".devpulse/showcase/role.txt")))
                .contains("role=showcase version=1.0 project=devpulse");
        assertThat(Files.readString(workspace.resolve(".devpulse/showcase/included.txt")))
                .contains("included by showcase");
    }
}
