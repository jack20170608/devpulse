package io.github.devpulse.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;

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

/** Guards task-level fields in the L2 language: outputs, env, vars, register, loop, retry and flags. */
class TaskFieldsTest {
    private static final String SCAN =
            "tasks:\n  - id: scan\n    shell: 'true'\n    outputs: [scan_id]\n    register: scan_result\n";

    @TempDir Path directory;

    private PulseConfiguration load(String yaml) throws IOException {
        var file = Files.createDirectories(directory.resolve(".workflow")).resolve("flow.yaml");
        Files.writeString(file, yaml);
        return PulseConfiguration.load(directory, file);
    }

    private static String use(String... fields) {
        return SCAN + "  - id: use\n" + String.join("", fields) + "    shell: 'true'\n";
    }

    @Test
    void parsesTaskFields() throws IOException {
        var configuration =
                load(
                        use(
                                "    needs: [scan]\n",
                                "    vars:\n      level: high\n",
                                "    environment:\n      SCAN_ID: '{{ scan_result.outputs.scan_id }}'\n      LEVEL: '{{ level }}'\n",
                                "    retries: 3\n    delay: 2s\n    timeout: 5m\n",
                                "    until: 'result.rc == 0'\n    failed_when: 'result.rc != 0'\n    when: 'scan_result.rc == 0'\n"));
        configuration.plan();
        var scan = configuration.tasks().get(0);
        var use = configuration.tasks().get(1);
        assertThat(scan.outputs()).containsExactly("scan_id");
        assertThat(scan.register()).isEqualTo("scan_result");
        assertThat(use.environment())
                .containsEntry("SCAN_ID", "{{ scan_result.outputs.scan_id }}")
                .containsEntry("LEVEL", "{{ level }}");
        assertThat(use.retries()).isEqualTo(3);
        assertThat(use.delay()).isEqualTo(Duration.ofSeconds(2));
        assertThat(use.timeout()).isEqualTo(Duration.ofMinutes(5));
        assertThat(use.until()).isEqualTo("result.rc == 0");
        assertThat(use.failedWhen()).isEqualTo("result.rc != 0");
        assertThat(use.when()).isEqualTo("scan_result.rc == 0");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalid")
    void rejects(String description, String yaml, String message) {
        assertThatThrownBy(() -> load(yaml).plan()).hasMessageContaining(message);
    }

    static Stream<Arguments> invalid() {
        return Stream.of(
                arguments(
                        "output key pattern",
                        use("    outputs: [Bad]\n"),
                        "Invalid or duplicate output key"),
                arguments(
                        "duplicate output",
                        use("    outputs: [a, a]\n"),
                        "Invalid or duplicate output key"),
                arguments(
                        "reserved env",
                        use("    environment:\n      DEVPULSE_X: 1\n"),
                        "Reserved environment name."),
                arguments(
                        "env variable name",
                        use("    environment:\n      1X: a\n"),
                        "Invalid environment name."),
                arguments(
                        "structured env",
                        use("    environment:\n      X: [a]\n"),
                        "Must be a scalar value."),
                arguments(
                        "register reference outside needs",
                        use("    environment:\n      X: '{{ scan_result.rc }}'\n"),
                        "can only be referenced by descendants"),
                arguments(
                        "duplicate register",
                        SCAN
                                + "  - id: dup\n    shell: 'true'\n    register: scan_result\n",
                        "Invalid or duplicate register name"),
                arguments(
                        "retries range", use("    retries: 11\n"), "Must be between 1 and 10."),
                arguments(
                        "zero timeout", use("    timeout: 0s\n"), "Must be a positive duration."),
                arguments(
                        "daemon outputs",
                        "tasks:\n  - id: db\n    outputs: [port]\n    daemon:\n      run: 'x'\n      ready:\n        cmd: 'true'\n",
                        "Daemon tasks do not support this field."));
    }

    @Test
    void fingerprintTracksRuntimeInputs() throws IOException {
        var plain = fingerprint(use("    needs: [scan]\n"));
        assertThat(fingerprint(use("    needs: [scan]\n    retries: 3\n"))).isNotEqualTo(plain);
        assertThat(fingerprint(use("    needs: [scan]\n    timeout: 1m\n"))).isNotEqualTo(plain);
        var literal = fingerprint(use("    needs: [scan]\n    environment:\n      X: a\n"));
        assertThat(literal).isNotEqualTo(plain);
        assertThat(fingerprint(use("    needs: [scan]\n    environment:\n      X: b\n")))
                .isNotEqualTo(literal);
    }

    private String fingerprint(String yaml) throws IOException {
        var configuration = load(yaml);
        return TaskFingerprints.of(configuration.tasks(), configuration.daemonOptions()).get("use");
    }
}
