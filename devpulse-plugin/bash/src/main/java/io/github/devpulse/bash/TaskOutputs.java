package io.github.devpulse.bash;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Reads the {@code key=value} file a task writes through {@code $DEVPULSE_OUTPUT}.
 *
 * <p>Declared outputs are a contract: an undeclared key, a missing declared key, a malformed line
 * or an oversized value fails the task instead of being passed on. Messages name keys and line
 * numbers only, because values come from external systems and are stored and displayed elsewhere.
 */
public final class TaskOutputs {
    public static final Pattern KEY = Pattern.compile("[a-z][a-z0-9_]*");
    public static final int MAX_KEYS = 32;
    public static final int MAX_KEY_LENGTH = 64;
    public static final int MAX_VALUE_BYTES = 4096;
    private static final long MAX_FILE_BYTES = 1024 * 1024;

    /** The output file broke the declared contract. */
    public static final class Invalid extends Exception {
        Invalid(String message) {
            super(message);
        }
    }

    private TaskOutputs() {}

    public static Map<String, String> read(Path file, List<String> declared)
            throws IOException, Invalid {
        if (Files.size(file) > MAX_FILE_BYTES) {
            throw new Invalid("Output file is larger than " + MAX_FILE_BYTES + " bytes.");
        }
        String text;
        try {
            text =
                    StandardCharsets.UTF_8
                            .newDecoder()
                            .onMalformedInput(CodingErrorAction.REPORT)
                            .onUnmappableCharacter(CodingErrorAction.REPORT)
                            .decode(ByteBuffer.wrap(Files.readAllBytes(file)))
                            .toString();
        } catch (CharacterCodingException exception) {
            throw new Invalid("Output file is not valid UTF-8.");
        }
        var outputs = new LinkedHashMap<String, String>();
        var lines = text.split("\n", -1);
        for (var index = 0; index < lines.length; index++) {
            var line =
                    lines[index].endsWith("\r")
                            ? lines[index].replaceAll("\r+$", "")
                            : lines[index];
            if (line.isBlank()) {
                continue;
            }
            var where = "Output line " + (index + 1) + ": ";
            var separator = line.indexOf('=');
            if (separator < 1) {
                throw new Invalid(where + "expected key=value.");
            }
            var key = line.substring(0, separator);
            if (!KEY.matcher(key).matches()) {
                throw new Invalid(where + "key must match " + KEY.pattern() + ".");
            }
            if (key.length() > MAX_KEY_LENGTH) {
                throw new Invalid(
                        where + "key " + key + " exceeds " + MAX_KEY_LENGTH + " characters.");
            }
            if (!declared.contains(key)) {
                throw new Invalid(where + "output is not declared: " + key);
            }
            var value = line.substring(separator + 1);
            if (value.getBytes(StandardCharsets.UTF_8).length > MAX_VALUE_BYTES) {
                throw new Invalid(
                        where + "value of " + key + " exceeds " + MAX_VALUE_BYTES + " bytes.");
            }
            outputs.put(key, value);
        }
        for (var key : declared) {
            if (!outputs.containsKey(key)) {
                throw new Invalid("Declared output was not produced: " + key);
            }
        }
        return outputs;
    }
}
