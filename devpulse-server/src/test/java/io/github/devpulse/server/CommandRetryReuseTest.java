package io.github.devpulse.server;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.execution.workflow.TaskDefinition;
import io.github.devpulse.execution.workflow.TaskOutcome;
import io.github.devpulse.execution.workflow.TaskResult;
import io.github.devpulse.execution.workflow.WorkflowConfiguration;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CommandRetryReuseTest {
    @TempDir Path root;

    private TaskDefinition commandTask() throws IOException {
        return WorkflowConfiguration.load(
                        root,
                        Path.of("flow.yaml"),
                        """
                        tasks:
                          - id: build
                            command: ["sh", "-c", "echo version=1.0 > \\"$DEVPULSE_OUTPUT\\""]
                            outputs: [version]
                        """)
                .plan()
                .task("build");
    }

    private static TaskResult result(Integer rc, Map<String, String> outputs) {
        return new TaskResult(
                TaskOutcome.SUCCESS, rc, "", "", false, false, 1, outputs, null, List.of(), null);
    }

    @Test
    void requiresExitCodeAndDeclaredOutputsForCommandReuse() throws Exception {
        var task = commandTask();
        assertThat(RunRetry.completeItem(task, result(0, Map.of("version", "1.0")))).isTrue();
        assertThat(RunRetry.completeItem(task, result(0, Map.of()))).isFalse();
        assertThat(RunRetry.completeItem(task, result(null, Map.of("version", "1.0")))).isFalse();
    }
}
