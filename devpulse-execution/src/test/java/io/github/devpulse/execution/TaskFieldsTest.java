package io.github.devpulse.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import io.github.devpulse.execution.workflow.TaskAction;
import io.github.devpulse.execution.workflow.WorkflowConfiguration;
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

/** Guards outputs, env inputs, retry and timeout: what parses, what is rejected, what reruns. */
class TaskFieldsTest {
    private static final String SCAN =
            "tasks:\n  - id: scan\n    register: scan\n    outputs: [scan_id]\n    shell: 'true'\n";

    @TempDir Path directory;

    private WorkflowConfiguration load(String yaml) throws IOException {
        var file = Files.createDirectories(directory.resolve(".workflow")).resolve("flow.yaml");
        Files.writeString(file, yaml);
        return WorkflowConfiguration.load(directory, file);
    }

    private static String use(String... fields) {
        return SCAN + "  - id: use\n" + String.join("", fields) + "    shell: 'true'\n";
    }

    @Test
    void parsesOutputsInputsRetryAndTimeout() throws IOException {
        var configuration =
                load(
                        use(
                                "    needs: [scan]\n",
                                "    environment:\n",
                                "      SCAN_ID: '{{ scan.outputs.scan_id }}'\n",
                                "      LEVEL: high\n",
                                "      COUNT: 3\n",
                                "    retries: 3\n    delay: 2s\n",
                                "    timeout: 5m\n"));
        configuration.plan();
        var scan = configuration.tasks().get(0);
        var use = configuration.tasks().get(1);
        var producer = (TaskAction.Shell) scan.action();
        assertThat(producer.outputs()).containsExactly("scan_id");
        assertThat(scan.retries()).isOne();
        assertThat(scan.delay()).isEqualTo(Duration.ZERO);
        assertThat(producer.timeout()).isNull();
        var shell = (TaskAction.Shell) use.action();
        assertThat(shell.environment().get("SCAN_ID").references())
                .containsExactly("scan.outputs.scan_id");
        assertThat(shell.environment().get("LEVEL").source()).isEqualTo("high");
        assertThat(shell.environment().get("COUNT").source()).isEqualTo("3");
        assertThat(use.retries()).isEqualTo(3);
        assertThat(use.delay()).isEqualTo(Duration.ofSeconds(2));
        assertThat(shell.timeout()).isEqualTo(Duration.ofMinutes(5));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalid")
    void rejects(String description, String yaml, String message) {
        assertThatThrownBy(() -> load(yaml).plan()).hasMessageContaining(message);
    }

    static Stream<Arguments> invalid() {
        var needs = "    needs: [scan]\n";
        return Stream.of(
                arguments(
                        "output key pattern", use("    outputs: [Bad]\n"), "unique names matching"),
                arguments(
                        "output key too long",
                        use("    outputs: [" + "a".repeat(65) + "]\n"),
                        "output key too long"),
                arguments(
                        "duplicate output", use("    outputs: [a, a]\n"), "unique names matching"),
                arguments(
                        "reserved variable",
                        use("    environment:\n      DEVPULSE_X: 1\n"),
                        "reserved environment name"),
                arguments(
                        "variable name",
                        use("    environment:\n      1X: a\n"),
                        "Invalid or reserved environment name"),
                arguments("structured value", use("    environment:\n      X: [a]\n"), "scalar"),
                arguments(
                        "interpolation",
                        use(needs, "    environment:\n      X: id-${needs.scan.outputs.scan_id}\n"),
                        "legacy needs reference"),
                arguments(
                        "run parameter",
                        use("    environment:\n      X: ${params.branch}\n"),
                        "not supported yet"),
                arguments(
                        "reference outside needs",
                        use("    environment:\n      X: '{{ scan.outputs.scan_id }}'\n"),
                        "Register scan must come from an ancestor via needs"),
                arguments(
                        "undeclared output",
                        use(needs, "    environment:\n      X: '{{ scan.outputs.other }}'\n"),
                        "Undeclared output: scan.outputs.other"),
                arguments("attempts range", use("    retries: 11\n"), "1 to 10"),
                arguments("fractional attempts", use("    retries: 1.5\n"), "integer"),
                arguments(
                        "unknown retry field",
                        use("    retry:\n      times: 2\n"),
                        "Legacy field retry"),
                arguments("zero timeout", use("    timeout: 0s\n"), "positive duration"),
                arguments(
                        "outputs on a daemon",
                        SCAN
                                + "  - id: db\n    outputs: [port]\n    daemon:\n      run: 'x'\n"
                                + "      ready:\n        cmd: 'true'\n",
                        "Unknown field: outputs"));
    }

    @Test
    void fingerprintFollowsOutputsInputsAndExecutionPolicy() throws IOException {
        var needs = "    needs: [scan]\n";
        var plain = fingerprint(use(needs));
        assertThat(fingerprint(use(needs, "    retries: 3\n"))).isNotEqualTo(plain);
        assertThat(fingerprint(use(needs, "    timeout: 1m\n"))).isNotEqualTo(plain);
        assertThat(fingerprint(use(needs, "    name: Display\n"))).isEqualTo(plain);
        assertThat(fingerprint(use(needs, "    outputs: [a]\n"))).isNotEqualTo(plain);
        var literal = fingerprint(use(needs, "    environment:\n      X: a\n"));
        assertThat(literal).isNotEqualTo(plain);
        assertThat(fingerprint(use(needs, "    environment:\n      X: b\n"))).isNotEqualTo(literal);
    }

    private String fingerprint(String yaml) throws IOException {
        var configuration = load(yaml);
        return configuration.plan().fingerprints().get("use");
    }
}
