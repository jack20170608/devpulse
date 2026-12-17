package io.github.devpulse.execution;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import io.github.devpulse.execution.workflow.WorkflowConfiguration;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Guards the workflow-file contract: one file is one workflow, the file name is the id, and unknown
 * fields, wrong types, blank commands, and daemon-only fields are rejected before any task runs.
 */
class InvalidWorkflowFileTest {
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
                        yaml("tasks:", "  - id: check", "    shell: 'true'", "extra: 1"),
                        "Unknown field: extra"),
                arguments(
                        "unknown task field",
                        "check",
                        yaml("tasks:", "  - id: check", "    attempts: 1", "    shell: 'true'"),
                        "Unknown field: attempts"),
                arguments(
                        "unknown daemon field",
                        "check",
                        yaml(
                                "tasks:",
                                "  - id: check",
                                "    daemon:",
                                "      run: 'true'",
                                "      shell: bash"),
                        "Unknown field: shell"),
                arguments(
                        "unknown ready field",
                        "server",
                        yaml(
                                "tasks:",
                                "  - id: server",
                                "    daemon:",
                                "      run: 'x'",
                                "      ready:",
                                "        cmd: 'true'",
                                "        retries: 1"),
                        "Unknown field: retries"),
                arguments(
                        "blank run command",
                        "check",
                        yaml("tasks:", "  - id: check", "    shell: '   '"),
                        "Expected a nonblank string"),
                arguments(
                        "missing tasks",
                        "check",
                        yaml("name: empty"),
                        "Required field is missing."),
                arguments(
                        "task id outside the allowed pattern",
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
                        "unknown task kind",
                        "check",
                        yaml("tasks:", "  - id: check", "    kind: service", "    shell: 'true'"),
                        "Legacy field kind: choose an action key"),
                arguments(
                        "daemon-only field on a batch task",
                        "check",
                        yaml("tasks:", "  - id: check", "    shell: 'true'", "    stopTimeout: 5s"),
                        "Unknown field: stopTimeout"),
                arguments(
                        "non-positive stop timeout",
                        "server",
                        yaml(
                                "tasks:",
                                "  - id: server",
                                "    daemon:",
                                "      run: 'x'",
                                "      ready:",
                                "        cmd: 'true'",
                                "      stopTimeout: 0s"),
                        "Expected a positive duration."));
    }
}
