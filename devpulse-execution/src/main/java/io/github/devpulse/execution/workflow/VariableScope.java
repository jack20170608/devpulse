package io.github.devpulse.execution.workflow;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** A read-only layer over its parent. A present YAML null is not an undefined name. */
public final class VariableScope {
    private final VariableScope parent;
    private final Map<String, ?> bindings;

    private VariableScope(VariableScope parent, Map<String, ?> bindings) {
        this.parent = parent;
        this.bindings = bindings;
    }

    public static VariableScope of(Map<String, ?> variables) {
        return new VariableScope(null, immutable(variables));
    }

    public VariableScope overlay(Map<String, ?> variables) {
        return new VariableScope(this, immutable(variables));
    }

    public VariableScope forItem(List<?> items, int index) {
        var loop =
                Map.of(
                        "index",
                        index + 1,
                        "index0",
                        index,
                        "first",
                        index == 0,
                        "last",
                        index == items.size() - 1);
        var values = new LinkedHashMap<String, Object>();
        values.put("item", items.get(index));
        values.put("loop", loop);
        return overlay(values);
    }

    public VariableScope forAttempt(TaskResult current) {
        return new VariableScope(this, Map.of("result", current));
    }

    public Object resolve(String path) {
        var parts = path.split("\\.", -1);
        var scope = this;
        while (scope != null && !scope.bindings.containsKey(parts[0])) {
            scope = scope.parent;
        }
        if (scope == null) {
            throw undefined(path);
        }
        Object value = scope.bindings.get(parts[0]);
        for (int i = 1; i < parts.length; i++) {
            var field = parts[i];
            if (value instanceof Map<?, ?> map && map.containsKey(field)) {
                value = map.get(field);
            } else if (value instanceof TaskResult result) {
                value =
                        switch (field) {
                            case "rc" -> result.rc();
                            case "stdout" -> result.stdout();
                            case "stderr" -> result.stderr();
                            case "stdoutTruncated" -> result.stdoutTruncated();
                            case "stderrTruncated" -> result.stderrTruncated();
                            case "failed" -> result.failed();
                            case "skipped" -> result.skipped();
                            case "attempts" -> result.attempts();
                            case "outputs" -> result.outputs();
                            case "item" -> result.item();
                            case "results" -> result.results();
                            default -> throw undefined(path);
                        };
            } else {
                throw undefined(path);
            }
        }
        return value;
    }

    private static IllegalArgumentException undefined(String path) {
        return new IllegalArgumentException("Undefined variable: " + path);
    }

    static Map<String, Object> immutable(Map<String, ?> values) {
        var copy = new LinkedHashMap<String, Object>();
        values.forEach((key, value) -> copy.put(key, freeze(value)));
        return Collections.unmodifiableMap(copy);
    }

    static Object freeze(Object value) {
        if (value instanceof List<?> list) {
            return list.stream().map(VariableScope::freeze).toList();
        }
        if (value instanceof Map<?, ?> map) {
            var copy = new LinkedHashMap<String, Object>();
            map.forEach((key, child) -> copy.put((String) key, freeze(child)));
            return Collections.unmodifiableMap(copy);
        }
        return value;
    }
}
