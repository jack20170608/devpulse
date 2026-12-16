package io.github.devpulse.execution;

/** A task ended in FAILED; the result carries its rc, output, attempts and optional error. */
public final class TaskFailure extends Exception {
    private final TaskResult result;

    public TaskFailure(TaskResult result) {
        super(result.error() == null ? "Task failed." : result.error());
        this.result = result;
    }

    public TaskResult result() {
        return result;
    }
}
