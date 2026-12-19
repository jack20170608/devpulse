package io.github.devpulse.execution.workflow;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** A language result, independent of the scheduler's node state and storage's reuse index. */
public record TaskResult(
        TaskOutcome outcome,
        Integer rc,
        String stdout,
        String stderr,
        boolean stdoutTruncated,
        boolean stderrTruncated,
        int attempts,
        Map<String, String> outputs,
        Object item,
        List<TaskResult> results,
        SkipReason skipReason) {

    public enum SkipReason {
        CONDITION_FALSE,
        EMPTY_LOOP,
        ALL_ITEMS_SKIPPED,
        DEPENDENCY_FAILED,
        ARGUMENT_SKIP,
        END_PLAY
    }

    public TaskResult {
        Objects.requireNonNull(outcome);
        if ((outcome == TaskOutcome.SKIPPED) != (skipReason != null)) {
            throw new IllegalArgumentException("Only skipped results require a skip reason.");
        }
        if (attempts < 0 || (skipReason != null && attempts != 0)) {
            throw new IllegalArgumentException("Invalid attempt count: " + attempts);
        }
        outputs = Map.copyOf(outputs);
        item = VariableScope.freeze(item);
        results = List.copyOf(results);
    }

    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    public boolean failed() {
        return outcome == TaskOutcome.FAILED;
    }

    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    public boolean skipped() {
        return outcome == TaskOutcome.SKIPPED;
    }

    public static TaskResult attempt(TaskOutcome outcome, Integer rc, int attempts, Object item) {
        return new TaskResult(
                outcome, rc, "", "", false, false, attempts, Map.of(), item, List.of(), null);
    }

    TaskResult classified(boolean failure) {
        return new TaskResult(
                failure ? TaskOutcome.FAILED : TaskOutcome.SUCCESS,
                rc,
                stdout,
                stderr,
                stdoutTruncated,
                stderrTruncated,
                attempts,
                outputs,
                item,
                results,
                null);
    }

    public static TaskResult skipped(Object item, SkipReason reason) {
        return new TaskResult(
                TaskOutcome.SKIPPED,
                null,
                "",
                "",
                false,
                false,
                0,
                Map.of(),
                item,
                List.of(),
                reason);
    }

    public static TaskResult aggregate(List<TaskResult> items) {
        int attempts = 0;
        var outcome = TaskOutcome.SKIPPED;
        for (var item : items) {
            if (outcome == TaskOutcome.FAILED || outcome == TaskOutcome.CANCELLED) {
                throw new IllegalArgumentException("No items may follow failure or cancellation.");
            }
            attempts = Math.addExact(attempts, item.attempts());
            if (!item.skipped()) {
                outcome = item.outcome();
            }
        }
        SkipReason reason = null;
        if (outcome == TaskOutcome.SKIPPED) {
            reason = items.isEmpty() ? SkipReason.EMPTY_LOOP : SkipReason.ALL_ITEMS_SKIPPED;
        }
        return new TaskResult(
                outcome, null, "", "", false, false, attempts, Map.of(), null, items, reason);
    }
}
