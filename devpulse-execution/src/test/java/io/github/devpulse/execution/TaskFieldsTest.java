package io.github.devpulse.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import io.github.devpulse.bash.TaskInput;
import io.github.devpulse.core.dag.TaskOptions;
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
            "tasks:\n  - id: scan\n    outputs: [scan_id]\n    spec:\n      run: 'true'\n";

    @TempDir Path directory;

    private PulseConfiguration load(String yaml) throws IOException {
        var file = Files.createDirectories(directory.resolve(".workflow")).resolve("flow.yaml");
        Files.writeString(file, yaml);
        return PulseConfiguration.load(directory, file);
    }

    private static String use(String... fields) {
        return SCAN + "  - id: use\n" + String.join("", fields) + "    spec:\n      run: 'true'\n";
    }

    @Test
    void parsesOutputsInputsRetryAndTimeout() throws IOException {
        var configuration =
                load(
                        use(
                                "    needs: [scan]\n",
                                "    env:\n",
                                "      SCAN_ID: ${needs.scan.outputs.scan_id}\n",
                                "      LEVEL: high\n",
                                "      COUNT: 3\n",
                                "    retry:\n      attempts: 3\n      delay: 2s\n",
                                "    timeout: 5m\n"));
        configuration.plan();
        var scan = configuration.tasks().get(0);
        var use = configuration.tasks().get(1);
        assertThat(scan.outputs()).containsExactly("scan_id");
        assertThat(scan.options()).isEqualTo(TaskOptions.DEFAULT);
        assertThat(use.inputs())
                .containsEntry("SCAN_ID", new TaskInput.OutputRef("scan", "scan_id"))
                .containsEntry("LEVEL", new TaskInput.Literal("high"))
                .containsEntry("COUNT", new TaskInput.Literal("3"));
        assertThat(use.options())
                .isEqualTo(new TaskOptions(3, Duration.ofSeconds(2), Duration.ofMinutes(5)));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalid")
    void rejects(String description, String yaml, String message) {
        assertThatThrownBy(() -> load(yaml).plan()).hasMessageContaining(message);
    }

    static Stream<Arguments> invalid() {
        var needs = "    needs: [scan]\n";
        return Stream.of(
                arguments("output key pattern", use("    outputs: [Bad]\n"), "Must match"),
                arguments(
                        "output key too long",
                        use("    outputs: [" + "a".repeat(65) + "]\n"),
                        "At most 64"),
                arguments("duplicate output", use("    outputs: [a, a]\n"), "Duplicate output: a"),
                arguments("reserved variable", use("    env:\n      DEVPULSE_X: 1\n"), "Reserved"),
                arguments("variable name", use("    env:\n      1X: a\n"), "Variable name"),
                arguments("structured value", use("    env:\n      X: [a]\n"), "scalar"),
                arguments(
                        "interpolation",
                        use(needs, "    env:\n      X: id-${needs.scan.outputs.scan_id}\n"),
                        "whole-value reference"),
                arguments(
                        "run parameter",
                        use("    env:\n      X: ${params.branch}\n"),
                        "not supported yet"),
                arguments(
                        "reference outside needs",
                        use("    env:\n      X: ${needs.scan.outputs.scan_id}\n"),
                        "scan is not listed in needs"),
                arguments(
                        "undeclared output",
                        use(needs, "    env:\n      X: ${needs.scan.outputs.other}\n"),
                        "scan does not declare output other"),
                arguments("attempts range", use("    retry:\n      attempts: 11\n"), "1 to 10"),
                arguments(
                        "fractional attempts", use("    retry:\n      attempts: 1.5\n"), "integer"),
                arguments(
                        "unknown retry field",
                        use("    retry:\n      times: 2\n"),
                        "Unknown field"),
                arguments("zero timeout", use("    timeout: 0s\n"), "positive duration"),
                arguments(
                        "outputs on a daemon",
                        SCAN
                                + "  - id: db\n    outputs: [port]\n    spec:\n      run: 'x'\n"
                                + "      ready:\n        cmd: 'true'\n",
                        "Daemon tasks do not support this field."));
    }

    @Test
    void fingerprintFollowsOutputsAndInputsButNotRetry() throws IOException {
        var needs = "    needs: [scan]\n";
        var plain = fingerprint(use(needs));
        assertThat(fingerprint(use(needs, "    retry:\n      attempts: 3\n    timeout: 1m\n")))
                .isEqualTo(plain);
        assertThat(fingerprint(use(needs, "    outputs: [a]\n"))).isNotEqualTo(plain);
        var literal = fingerprint(use(needs, "    env:\n      X: a\n"));
        assertThat(literal).isNotEqualTo(plain);
        assertThat(fingerprint(use(needs, "    env:\n      X: b\n"))).isNotEqualTo(literal);
    }

    private String fingerprint(String yaml) throws IOException {
        var configuration = load(yaml);
        return TaskFingerprints.of(configuration.tasks(), configuration.daemonOptions()).get("use");
    }
}
