package io.github.devpulse.execution;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** The small, explicit result model exposed to expressions and history. */
public record TaskResult(
        TaskOutcome outcome,
        int rc,
        String stdout,
        String stderr,
        int attempts,
        Map<String, String> outputs,
        Object item,
        List<TaskResult> results,
        String error) {
    public TaskResult {
        Objects.requireNonNull(outcome, "outcome");
        stdout = stdout == null ? "" : stdout;
        stderr = stderr == null ? "" : stderr;
        outputs =
                outputs == null
                        ? Map.of()
                        : Collections.unmodifiableMap(new LinkedHashMap<>(outputs));
        results = results == null ? List.of() : List.copyOf(results);
    }

    public boolean failed() {
        return outcome == TaskOutcome.FAILED;
    }

    public boolean skipped() {
        return outcome == TaskOutcome.SKIPPED;
    }

    public static TaskResult success(
            int rc,
            String stdout,
            String stderr,
            int attempts,
            Map<String, String> outputs,
            Object item) {
        return new TaskResult(
                TaskOutcome.SUCCESS, rc, stdout, stderr, attempts, outputs, item, List.of(), null);
    }

    public static TaskResult skipped(Object item) {
        return new TaskResult(TaskOutcome.SKIPPED, 0, "", "", 0, Map.of(), item, List.of(), null);
    }

    public static TaskResult failed(String message, int rc, String stdout, String stderr, int attempts, Object item) {
        return new TaskResult(
                TaskOutcome.FAILED,
                rc,
                stdout,
                stderr,
                attempts,
                Map.of(),
                item,
                List.of(),
                message);
    }

    /** Expression-facing view of the result. */
    public Map<String, Object> toMap() {
        var map = new LinkedHashMap<String, Object>();
        map.put("rc", rc);
        map.put("stdout", stdout);
        map.put("stderr", stderr);
        map.put("failed", failed());
        map.put("skipped", skipped());
        map.put("attempts", attempts);
        map.put("outputs", outputs);
        if (item != null) {
            map.put("item", item);
        }
        if (!results.isEmpty()) {
            map.put("results", results.stream().map(TaskResult::toMap).toList());
        }
        if (error != null) {
            map.put("error", error);
        }
        return map;
    }
}
