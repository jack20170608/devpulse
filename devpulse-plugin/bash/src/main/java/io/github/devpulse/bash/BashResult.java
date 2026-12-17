package io.github.devpulse.bash;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** A normal process exit, before any workflow-specific failure policy is applied. */
public record BashResult(
        int exitCode,
        Map<String, String> outputs,
        String stdout,
        String stderr,
        boolean stdoutTruncated,
        boolean stderrTruncated) {
    public BashResult(int exitCode, Map<String, String> outputs) {
        this(exitCode, outputs, "", "", false, false);
    }

    public BashResult {
        outputs = Collections.unmodifiableMap(new LinkedHashMap<>(outputs));
    }
}
