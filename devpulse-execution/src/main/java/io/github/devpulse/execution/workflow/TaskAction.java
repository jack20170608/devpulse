package io.github.devpulse.execution.workflow;

import io.github.devpulse.core.dag.DaemonOptions;
import io.github.devpulse.execution.workflow.ExpressionEngine.Condition;
import java.time.Duration;
import java.util.List;
import java.util.Map;

public sealed interface TaskAction {
    default String key() {
        return switch (this) {
            case Shell ignored -> "shell";
            case Daemon ignored -> "daemon";
            case Debug ignored -> "debug";
            case Assert ignored -> "assert";
            case Fail ignored -> "fail";
        };
    }

    record Shell(
            Template script,
            Map<String, Template> environment,
            Template chdir,
            List<String> outputs,
            Duration timeout,
            Condition failedWhen)
            implements TaskAction {
        public Shell {
            environment = Map.copyOf(environment);
            outputs = List.copyOf(outputs);
        }
    }

    record Daemon(
            Template run,
            Template ready,
            DaemonOptions options,
            Template stop,
            Duration stopTimeout)
            implements TaskAction {}

    record Debug(Template message) implements TaskAction {}

    record Assert(Condition that, Template message) implements TaskAction {}

    record Fail(Template message) implements TaskAction {}
}
