package io.github.devpulse.bash;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** What a finished Bash task hands to its dependents: the exit code and its declared outputs. */
public record BashResult(int exitCode, Map<String, String> outputs) {
    public BashResult {
        outputs = Collections.unmodifiableMap(new LinkedHashMap<>(outputs));
    }
}
