package io.github.devpulse.execution.workflow;

import java.util.ArrayList;
import java.util.List;

/** A whole reference retains its type. Interpolated text is never parsed a second time. */
public final class Template {
    private record Slot(int start, int end, String path) {}

    private final String source;
    private final List<Slot> slots;

    public Template(String source) {
        this.source = source;
        var parts = new ArrayList<Slot>();
        if (source.contains("{%")) {
            throw new IllegalArgumentException("Template directives are not supported.");
        }
        int cursor = 0;
        while (true) {
            int start = source.indexOf("{{", cursor);
            if (start < 0) break;
            int end = source.indexOf("}}", start + 2);
            if (end < 0) throw new IllegalArgumentException("Unclosed template reference.");
            var path = source.substring(start + 2, end).strip();
            if (!ExpressionEngine.PATH.matcher(path).matches()) {
                throw new IllegalArgumentException("Expected a variable path inside {{ }}.");
            }
            cursor = end + 2;
            parts.add(new Slot(start, cursor, path));
        }
        slots = List.copyOf(parts);
    }

    public String source() {
        return source;
    }

    public List<String> references() {
        return slots.stream().map(Slot::path).toList();
    }

    public boolean wholeReference() {
        return slots.size() == 1
                && slots.getFirst().start() == 0
                && slots.getFirst().end() == source.length();
    }

    public Object render(VariableScope scope) {
        if (wholeReference()) return scope.resolve(slots.getFirst().path());
        if (slots.isEmpty()) return source;
        var rendered = new StringBuilder();
        int position = 0;
        for (var slot : slots) {
            rendered.append(source, position, slot.start());
            rendered.append(scalar(scope.resolve(slot.path())));
            position = slot.end();
        }
        return rendered.append(source, position, source.length()).toString();
    }

    public String text(VariableScope scope) {
        return scalar(render(scope));
    }

    private static String scalar(Object value) {
        if (value instanceof String || value instanceof Number || value instanceof Boolean) {
            return value.toString();
        }
        throw new IllegalArgumentException("Expected a non-null scalar for text interpolation.");
    }
}
