package io.github.devpulse.bash;

import io.github.devpulse.core.dag.TaskOptions;
import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * One Bash task as the workflow file describes it.
 *
 * @param outputs the keys this task promises to write through {@code $DEVPULSE_OUTPUT}
 * @param inputs environment variables set for the task, by variable name
 * @param options attempts, retry delay and per-attempt timeout
 */
public record BashTaskDefinition(
        String name,
        String command,
        List<String> needs,
        Daemon daemon,
        List<String> outputs,
        Map<String, TaskInput> inputs,
        TaskOptions options) {
    public BashTaskDefinition {
        Objects.requireNonNull(name, "name");
        command = Objects.requireNonNull(command, "command").replace("\r\n", "\n");
        needs = List.copyOf(new LinkedHashSet<>(needs));
        outputs = List.copyOf(outputs);
        inputs = Collections.unmodifiableMap(new LinkedHashMap<>(inputs));
        Objects.requireNonNull(options, "options");
    }

    public BashTaskDefinition(String name, String command, List<String> needs) {
        this(name, command, needs, null);
    }

    public BashTaskDefinition(String name, String command, List<String> needs, Daemon daemon) {
        this(name, command, needs, daemon, List.of(), Map.of(), TaskOptions.DEFAULT);
    }

    public record Daemon(String readyCommand, String stopCommand, Duration stopTimeout) {
        public Daemon {
            Objects.requireNonNull(readyCommand, "readyCommand");
            Objects.requireNonNull(stopTimeout, "stopTimeout");
        }
    }
}
