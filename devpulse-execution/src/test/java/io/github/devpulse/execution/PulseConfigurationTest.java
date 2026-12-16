package io.github.devpulse.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import com.typesafe.config.ConfigException;
import io.github.devpulse.core.dag.DaemonOptions;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** Guards the L2 workflow file contract: strict fields, one action and clear errors. */
class PulseConfigurationTest {
    @TempDir Path directory;

    private PulseConfiguration load(String id, String yaml) throws IOException {
        var workflows = Files.createDirectories(directory.resolve(".workflow"));
        var file = workflows.resolve(id + ".yaml");
        Files.writeString(file, yaml);
        return PulseConfiguration.load(directory, file);
    }

    private static String yaml(String... lines) {
        return String.join("\n", lines) + "\n";
    }

    @Test
    void appliesDocumentedDefaults() throws IOException {
        var configuration = load("check", yaml("tasks:", "  - id: check", "    shell: 'true'"));
        assertThat(configuration.workflowId()).isEqualTo("check");
        assertThat(configuration.name()).isEqualTo("check");
        assertThat(configuration.tasks()).extracting(WorkflowTask::id).containsExactly("check");
        assertThat(configuration.tasks().get(0).actionKind()).isEqualTo("shell");
        assertThat(configuration.tasks().get(0).retries()).isEqualTo(1);
        assertThat(configuration.daemonOptions()).isEmpty();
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
        var options = configuration.daemonOptions().get("server");
        assertThat(options.checkInterval()).isEqualTo(Duration.ofMillis(250));
        assertThat(options.readyTimeout())
                .isEqualTo(DaemonOptions.DEFAULT.readyTimeout());
        assertThat(options.checkTimeout())
                .isEqualTo(DaemonOptions.DEFAULT.checkTimeout());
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
        assertThat(configuration.name()).isEqualTo("Build pipeline");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidWorkflows")
    void rejectsInvalidWorkflow(String description, String id, String yaml, String message) {
        assertThatThrownBy(() -> load(id, yaml)).hasMessageContaining(message);
    }

    static Stream<Arguments> invalidWorkflows() {
        return Stream.of(
                arguments(
                        "unknown top-level field",
                        "check",
                        yaml(
                                "tasks:",
                                "  - id: check",
                                "    shell: 'true'",
                                "extra: 1"),
                        "Unknown field: extra"),
                arguments(
                        "unknown task field",
                        "check",
                        yaml(
                                "tasks:",
                                "  - id: check",
                                "    unknown: 1",
                                "    shell: 'true'"),
                        "Unknown field: unknown"),
                arguments(
                        "two actions",
                        "check",
                        yaml(
                                "tasks:",
                                "  - id: check",
                                "    shell: 'true'",
                                "    debug: hi"),
                        "exactly one action"),
                arguments(
                        "blank shell",
                        "check",
                        yaml("tasks:", "  - id: check", "    shell: '   '"),
                        "Must not be blank"),
                arguments(
                        "missing tasks",
                        "check",
                        yaml("name: empty"),
                        "Required field is missing."),
                arguments(
                        "bad task id",
                        "check",
                        yaml("tasks:", "  - id: Check", "    shell: 'true'"),
                        "Must match [a-z][a-z0-9_-]*"),
                arguments(
                        "duplicate task id",
                        "check",
                        yaml(
                                "tasks:",
                                "  - id: check",
                                "    shell: 'true'",
                                "  - id: check",
                                "    shell: 'false'"),
                        "Duplicate task id: check"),
                arguments(
                        "daemon loop",
                        "server",
                        yaml(
                                "tasks:",
                                "  - id: server",
                                "    daemon:",
                                "      run: 'x'",
                                "      ready:",
                                "        cmd: 'true'",
                                "    loop: [a]"),
                        "Daemon tasks do not support this field."),
                arguments(
                        "zero ready timeout",
                        "server",
                        yaml(
                                "tasks:",
                                "  - id: server",
                                "    daemon:",
                                "      run: 'x'",
                                "      ready:",
                                "        cmd: 'true'",
                                "        timeout: 0s"),
                        "Must be a positive duration."));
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
        assertThatThrownBy(configuration::plan)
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
        assertThatThrownBy(configuration::plan)
                .isInstanceOf(ConfigException.BadValue.class)
                .hasMessageContaining("needs");
    }

    @Test
    void reportsMissingWorkflowFile() {
        var file = directory.resolve(".workflow").resolve("missing.yaml");
        assertThatThrownBy(() -> PulseConfiguration.load(directory, file))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("Workflow not found");
    }

    @Test
    void reportsEmptyWorkflow() throws IOException {
        var workflows = Files.createDirectories(directory.resolve(".workflow"));
        var file = workflows.resolve("empty.yaml");
        Files.writeString(file, "{}\n");
        assertThatThrownBy(() -> PulseConfiguration.load(directory, file))
                .isInstanceOf(ConfigException.BadValue.class)
                .hasMessageContaining("at least one task");
    }

    @Test
    void rejectsDuplicateYamlKey() {
        var duplicate =
                yaml("tasks:", "  - id: check", "    shell: 'true'", "    shell: 'false'");
        assertThatThrownBy(() -> load("check", duplicate))
                .hasMessageContaining("Duplicate YAML key: shell");
    }
}
