package io.github.devpulse.execution;

import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** One leaf task in the L2 workflow language. */
public record WorkflowTask(
        String id,
        String name,
        List<String> needs,
        Map<String, Object> vars,
        TaskAction action,
        List<String> outputs,
        Map<String, String> environment,
        String chdir,
        String register,
        String when,
        Object loop,
        int retries,
        Duration delay,
        String until,
        String failedWhen,
        Duration timeout) {
    public WorkflowTask {
        needs = List.copyOf(needs);
        vars = Collections.unmodifiableMap(new LinkedHashMap<>(vars));
        outputs = List.copyOf(outputs);
        environment = Collections.unmodifiableMap(new LinkedHashMap<>(environment));
        delay = delay == null ? Duration.ZERO : delay;
        retries = Math.max(1, retries);
    }

    public boolean isDaemon() {
        return action instanceof TaskAction.Daemon;
    }

    public String displayName() {
        return name == null || name.isBlank() ? id : name;
    }

    public String actionKind() {
        return action.kind();
    }

    public String command() {
        return switch (action) {
            case TaskAction.Shell shell -> shell.command();
            case TaskAction.Daemon daemon -> daemon.run();
            case TaskAction.Debug debug -> debug.msg();
            case TaskAction.Assert assertion -> assertion.that();
            case TaskAction.Fail failure -> failure.msg();
        };
    }
}
