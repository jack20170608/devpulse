package io.github.devpulse.execution;

import io.github.devpulse.core.dag.DaemonOptions;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * The per-node execution fingerprint recorded in a run's manifest.
 *
 * <p>It covers the inputs that change what a node does, so a retry can invalidate only the nodes
 * that are genuinely affected. Description-like settings such as the display name are excluded.
 */
public final class TaskFingerprints {
    private static final String NUL = "\u0000";

    private TaskFingerprints() {}

    /** Fingerprint every task in the configuration, keyed by task id in configuration order. */
    public static Map<String, String> of(
            List<WorkflowTask> tasks,
            Map<String, DaemonOptions> daemonOptions,
            Map<String, Object> workflowVars) {
        var result = new LinkedHashMap<String, String>();
        for (var task : tasks) {
            result.put(
                    task.id(),
                    of(task, daemonOptions.get(task.id()), workflowVars == null ? Map.of() : workflowVars));
        }
        return result;
    }

    public static Map<String, String> of(
            List<WorkflowTask> tasks, Map<String, DaemonOptions> daemonOptions) {
        return of(tasks, daemonOptions, Map.of());
    }

    static String of(WorkflowTask task, DaemonOptions options, Map<String, Object> workflowVars) {
        var parts = new ArrayList<String>();
        parts.add("type=" + task.actionKind());
        parts.add("action=" + canonical(task.action()));
        parts.add("needs=" + String.join(",", new TreeSet<>(task.needs())));
        parts.add("workflowVars=" + canonical(workflowVars));
        parts.add("vars=" + canonical(task.vars()));
        parts.add("environment=" + canonical(task.environment()));
        parts.add("chdir=" + (task.chdir() == null ? "" : task.chdir()));
        parts.add("outputs=" + String.join(",", new TreeSet<>(task.outputs())));
        parts.add("register=" + (task.register() == null ? "" : task.register()));
        parts.add("when=" + (task.when() == null ? "" : task.when()));
        parts.add("loop=" + canonical(task.loop()));
        parts.add("retries=" + task.retries());
        parts.add("delay=" + task.delay().toNanos());
        parts.add("until=" + (task.until() == null ? "" : task.until()));
        parts.add("failedWhen=" + (task.failedWhen() == null ? "" : task.failedWhen()));
        parts.add("timeout=" + (task.timeout() == null ? "" : task.timeout().toNanos()));
        if (task.action() instanceof TaskAction.Daemon daemon) {
            var effective = options == null ? DaemonOptions.DEFAULT : options;
            parts.add("stop=" + (daemon.spec().stopCommand() == null ? "" : daemon.spec().stopCommand()));
            parts.add("stopTimeout=" + daemon.spec().stopTimeout().toNanos());
            parts.add("ready.interval=" + effective.checkInterval().toNanos());
            parts.add("ready.timeout=" + effective.readyTimeout().toNanos());
            parts.add("ready.checkTimeout=" + effective.checkTimeout().toNanos());
        }
        return sha256(String.join(NUL, parts));
    }

    private static String canonical(Object value) {
        if (value == null) {
            return "null";
        }
        if (value instanceof Map<?, ?> map) {
            var ordered = new TreeMap<String, Object>();
            for (var entry : map.entrySet()) {
                ordered.put(String.valueOf(entry.getKey()), entry.getValue());
            }
            var builder = new StringBuilder("{");
            var first = true;
            for (var entry : ordered.entrySet()) {
                if (!first) {
                    builder.append(',');
                }
                first = false;
                builder.append(entry.getKey()).append('=').append(canonical(entry.getValue()));
            }
            return builder.append('}').toString();
        }
        if (value instanceof List<?> list) {
            var builder = new StringBuilder("[");
            for (var index = 0; index < list.size(); index++) {
                if (index > 0) {
                    builder.append(',');
                }
                builder.append(canonical(list.get(index)));
            }
            return builder.append(']').toString();
        }
        if (value instanceof TaskAction action) {
            return switch (action) {
                case TaskAction.Shell shell -> "shell:" + shell.command();
                case TaskAction.Daemon daemon ->
                        "daemon:" + daemon.run() + "," + canonical(daemon.spec());
                case TaskAction.Debug debug -> "debug:" + debug.msg();
                case TaskAction.Assert assertion ->
                        "assert:" + assertion.that() + "," + assertion.msg();
                case TaskAction.Fail failure -> "fail:" + failure.msg();
            };
        }
        if (value instanceof TaskAction.DaemonSpec spec) {
            return spec.readyCommand()
                    + ","
                    + spec.readyTimeout().toNanos()
                    + ","
                    + spec.checkInterval().toNanos()
                    + ","
                    + spec.checkTimeout().toNanos()
                    + ","
                    + (spec.stopCommand() == null ? "" : spec.stopCommand())
                    + ","
                    + spec.stopTimeout().toNanos();
        }
        return String.valueOf(value);
    }

    private static String sha256(String value) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            var bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            var hex = new StringBuilder(bytes.length * 2);
            for (var b : bytes) {
                hex.append(Character.forDigit((b >> 4) & 0xF, 16));
                hex.append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is required by every JRE", exception);
        }
    }
}
