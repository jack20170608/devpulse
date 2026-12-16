package io.github.devpulse.execution;

import io.github.devpulse.bash.BashTaskDefinition;
import io.github.devpulse.core.dag.DaemonOptions;
import io.github.devpulse.core.dag.TaskOptions;
import java.time.Duration;

/** The task actions the L2 language executes. */
public sealed interface TaskAction
        permits TaskAction.Shell,
                TaskAction.Daemon,
                TaskAction.Debug,
                TaskAction.Assert,
                TaskAction.Fail {

    default String kind() {
        return switch (this) {
            case Shell ignored -> "shell";
            case Daemon ignored -> "daemon";
            case Debug ignored -> "debug";
            case Assert ignored -> "assert";
            case Fail ignored -> "fail";
        };
    }

    record Shell(String command) implements TaskAction {}

    record Daemon(String run, DaemonSpec spec) implements TaskAction {
        public BashTaskDefinition.Daemon toBash() {
            return new BashTaskDefinition.Daemon(
                    spec.readyCommand(), spec.stopCommand(), spec.stopTimeout());
        }

        public DaemonOptions options() {
            return new DaemonOptions(
                    spec.readyTimeout(), spec.checkInterval(), spec.checkTimeout());
        }
    }

    record Debug(String msg) implements TaskAction {}

    record Assert(String that, String msg) implements TaskAction {}

    record Fail(String msg) implements TaskAction {}

    record DaemonSpec(
            String readyCommand,
            Duration readyTimeout,
            Duration checkInterval,
            Duration checkTimeout,
            String stopCommand,
            Duration stopTimeout) {}

    static TaskOptions noRetry() {
        return new TaskOptions(1, Duration.ZERO, null);
    }
}
