package io.github.devpulse.review;

import io.github.devpulse.execution.workflow.TaskAction;
import io.github.devpulse.execution.workflow.TaskDefinition;
import java.util.List;

public final class TaskDetails {
    private TaskDetails() {}

    public static String source(TaskDefinition task) {
        return switch (task.action()) {
            case TaskAction.Shell shell -> shell.script().source();
            case TaskAction.Command command ->
                    command.command() != null
                            ? command.command().source()
                            : String.join(
                                    " ",
                                    command.argv().stream().map(value -> value.source()).toList());
            case TaskAction.Daemon daemon -> daemon.run().source();
            case TaskAction.Debug debug -> debug.message().source();
            case TaskAction.Fail fail -> fail.message().source();
            case TaskAction.Assert assertion -> assertion.that().source();
            case TaskAction.Meta meta -> meta.operation();
        };
    }

    public static List<String> daemonDetails(TaskDefinition task) {
        if (!(task.action() instanceof TaskAction.Daemon daemon)) {
            return List.of();
        }
        var options = daemon.options();
        return List.of(
                "Type: daemon; needs waits for readiness",
                "Readiness / Bash: " + daemon.ready().source(),
                "Readiness timeout: "
                        + options.readyTimeout()
                        + "; interval: "
                        + options.checkInterval()
                        + "; check timeout: "
                        + options.checkTimeout(),
                "Lifecycle: user-managed; no automatic stop",
                "Stop / Bash: "
                        + (daemon.stop() == null
                                ? "(terminate owned process tree)"
                                : daemon.stop().source()),
                "Stop timeout: " + daemon.stopTimeout());
    }
}
