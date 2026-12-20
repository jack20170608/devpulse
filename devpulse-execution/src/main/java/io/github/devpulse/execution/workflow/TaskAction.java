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
            case Command ignored -> "command";
            case Daemon ignored -> "daemon";
            case Debug ignored -> "debug";
            case Assert ignored -> "assert";
            case Fail ignored -> "fail";
            case Meta ignored -> "meta";
        };
    }

    /** Declared output keys for actions that run a process; other actions produce none. */
    default List<String> outputs() {
        return List.of();
    }

    record Shell(
            Template script,
            Map<String, Template> environment,
            Template chdir,
            Template creates,
            Template removes,
            List<String> outputs,
            Duration timeout,
            Condition failedWhen)
            implements TaskAction {
        public Shell {
            environment = Map.copyOf(environment);
            outputs = List.copyOf(outputs);
        }
    }

    /** A direct argv invocation: no shell expansion and no Bash syntax. */
    record Command(
            Template command,
            List<Template> argv,
            Map<String, Template> environment,
            Template chdir,
            Template creates,
            Template removes,
            List<String> outputs,
            Duration timeout,
            Condition failedWhen)
            implements TaskAction {
        public Command {
            environment = Map.copyOf(environment);
            argv = List.copyOf(argv);
            outputs = List.copyOf(outputs);
            if ((command == null) == argv.isEmpty()) {
                throw new IllegalArgumentException("command requires a string or a nonempty list");
            }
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

    /** A scheduler-only operation; no process is started. */
    record Meta(String operation) implements TaskAction {}
}
