package io.github.devpulse.execution.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TaskFingerprintsTest {
    @TempDir Path directory;

    private String fingerprint(String needs, String outputs) throws Exception {
        var yaml =
                """
                tasks:
                  - {id: a, debug: a}
                  - {id: b, debug: b}
                  - id: c
                    needs: %s
                    shell: echo c
                    outputs: %s
                """
                        .formatted(needs, outputs);
        return WorkflowConfiguration.load(directory, Path.of("flow.yaml"), yaml)
                .plan()
                .fingerprints()
                .get("c");
    }

    @Test
    void declarationOrderOfNeedsAndOutputsDoesNotChangeTheFingerprint() throws Exception {
        assertThat(fingerprint("[a, b]", "[x, y]")).isEqualTo(fingerprint("[b, a]", "[y, x]"));
    }
}
