package io.github.devpulse.execution.workflow;

import java.util.ArrayList;
import java.util.List;

/** Splits the string form of command into argv without shell expansion. */
final class CommandLine {
    private CommandLine() {}

    static List<String> split(String source) {
        var result = new ArrayList<String>();
        var current = new StringBuilder();
        var quote = 0;
        var escaped = false;
        var started = false;
        for (var index = 0; index < source.length(); index++) {
            var character = source.charAt(index);
            if (escaped) {
                current.append(character);
                escaped = false;
                started = true;
                continue;
            }
            if (character == '\\' && quote != '\'') {
                escaped = true;
                continue;
            }
            if (quote != 0) {
                if (character == quote) quote = 0;
                else current.append(character);
                started = true;
                continue;
            }
            if (character == '\'' || character == '"') {
                quote = character;
                started = true;
                continue;
            }
            if (Character.isWhitespace(character)) {
                if (started) {
                    result.add(current.toString());
                    current.setLength(0);
                    started = false;
                }
                continue;
            }
            current.append(character);
            started = true;
        }
        if (escaped) throw new IllegalArgumentException("Unfinished escape in command.");
        if (quote != 0) throw new IllegalArgumentException("Unclosed quote in command.");
        if (started) result.add(current.toString());
        if (result.isEmpty()) throw new IllegalArgumentException("Command must not be blank.");
        return List.copyOf(result);
    }
}
