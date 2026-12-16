package io.github.devpulse.execution;

/** The final outcome of one workflow task. */
public enum TaskOutcome {
    SUCCESS,
    SKIPPED,
    FAILED,
    CANCELLED
}
