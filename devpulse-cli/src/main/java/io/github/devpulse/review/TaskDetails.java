package io.github.devpulse.review;

import io.github.devpulse.core.dag.DaemonOptions;
import io.github.devpulse.execution.TaskAction;
import io.github.devpulse.execution.WorkflowTask;
import java.util.List;

public final class TaskDetails {
    private TaskDetails() {}

    public static List<String> daemonDetails(WorkflowTask task, DaemonOptions options) {
        if (!(task.action() instanceof TaskAction.Daemon daemon)) {
            return List.of();
        }
        var spec = daemon.spec();
        return List.of(
                "Type: daemon; needs waits for readiness",
                "Readiness / Bash: " + spec.readyCommand(),
                "Readiness timeout: "
                        + options.readyTimeout()
                        + "; interval: "
                        + options.checkInterval()
                        + "; check timeout: "
                        + options.checkTimeout(),
                "Lifecycle: user-managed; no automatic stop",
                "Stop / Bash: "
                        + (spec.stopCommand() == null
                                ? "(terminate owned process tree)"
                                : spec.stopCommand()),
                "Stop timeout: " + spec.stopTimeout());
    }
}
