package io.github.devpulse.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.typesafe.config.ConfigException;
import io.github.devpulse.core.dag.DaemonOptions;
import io.github.devpulse.execution.workflow.TaskAction;
import io.github.devpulse.execution.workflow.TaskDefinition;
import io.github.devpulse.execution.workflow.WorkflowConfiguration;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Guards the workflow-file contract: one file is one workflow, the file name is the id, and unknown
 * fields, wrong types, blank commands, and daemon-only fields are rejected before any task runs.
 */
class WorkflowFileTest {
    @TempDir Path directory;

    private WorkflowConfiguration load(String id, String yaml) throws IOException {
        var workflows = directory.resolve(".workflow");
        Files.createDirectories(workflows);
        var file = workflows.resolve(id + ".yaml");
        Files.writeString(file, yaml);
        return WorkflowConfiguration.load(directory, file);
    }

    private static String yaml(String... lines) {
        return String.join("\n", lines) + "\n";
    }

    @Test
    void appliesDocumentedDefaults() throws IOException {
        var configuration = load("check", yaml("tasks:", "  - id: check", "    shell: 'true'"));
        assertThat(configuration.workflowId()).isEqualTo("check");
        assertThat(configuration.name()).isEqualTo("check");
        assertThat(configuration.tasks()).extracting(TaskDefinition::id).containsExactly("check");
        assertThat(configuration.tasks().getFirst().action()).isInstanceOf(TaskAction.Shell.class);
    }

    @Test
    void parsesDaemonReadyOptions() throws IOException {
        var configuration =
                load(
                        "server",
                        yaml(
                                "tasks:",
                                "  - id: server",
                                "    daemon:",
                                "      run: 'node server.js'",
                                "      ready:",
                                "        cmd: 'true'",
                                "        interval: 250ms"));
        var options = ((TaskAction.Daemon) configuration.tasks().getFirst().action()).options();
        assertThat(options.checkInterval()).isEqualTo(Duration.ofMillis(250));
        assertThat(options.readyTimeout()).isEqualTo(DaemonOptions.DEFAULT.readyTimeout());
        assertThat(options.checkTimeout()).isEqualTo(DaemonOptions.DEFAULT.checkTimeout());
    }

    @Test
    void keepsTheDisplayNameFromTheFile() throws IOException {
        var configuration =
                load(
                        "build",
                        yaml(
                                "name: Build pipeline",
                                "tasks:",
                                "  - id: check",
                                "    shell: 'true'"));
        assertThat(configuration.workflowId()).isEqualTo("build");
        assertThat(configuration.name()).isEqualTo("Build pipeline");
    }

    @Test
    void rejectsUnknownDependency() throws IOException {
        var configuration =
                load(
                        "check",
                        yaml(
                                "tasks:",
                                "  - id: check",
                                "    needs: [missing]",
                                "    shell: 'true'"));
        assertThatThrownBy(() -> configuration.plan())
                .isInstanceOf(ConfigException.BadValue.class)
                .hasMessageContaining("needs");
    }

    @Test
    void rejectsDependencyCycle() throws IOException {
        var configuration =
                load(
                        "check",
                        yaml(
                                "tasks:",
                                "  - id: a",
                                "    needs: [b]",
                                "    shell: 'true'",
                                "  - id: b",
                                "    needs: [a]",
                                "    shell: 'true'"));
        assertThatThrownBy(() -> configuration.plan())
                .isInstanceOf(ConfigException.BadValue.class)
                .hasMessageContaining("needs");
    }

    @Test
    void reportsMissingWorkflowFile() {
        var file = directory.resolve(".workflow").resolve("missing.yaml");
        assertThatThrownBy(() -> WorkflowConfiguration.load(directory, file))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("Workflow not found");
    }

    @Test
    void reportsEmptyWorkflow() throws IOException {
        var workflows = directory.resolve(".workflow");
        Files.createDirectories(workflows);
        var file = workflows.resolve("empty.yaml");
        Files.writeString(file, "{}\n");
        assertThatThrownBy(() -> WorkflowConfiguration.load(directory, file))
                .isInstanceOf(ConfigException.BadValue.class)
                .hasMessageContaining("workflow.tasks")
                .hasMessageContaining("Required field is missing.");
    }

    @Test
    void rejectsDuplicateYamlKey() {
        var duplicate =
                yaml(
                        "tasks:",
                        "  - id: check",
                        "    daemon:",
                        "      run: 'true'",
                        "      run: 'false'");
        assertThatThrownBy(() -> load("check", duplicate))
                .hasMessageContaining("Duplicate YAML key: run");
    }
}
