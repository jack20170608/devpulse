package io.github.devpulse.bash;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** Guards the output-file contract: declared keys only, all of them, within the size limits. */
class TaskOutputsTest {
    @TempDir Path directory;

    private Path file(String content) throws IOException {
        return Files.writeString(directory.resolve("out.env"), content);
    }

    @Test
    void readsDeclaredKeysAndKeepsTheLastValue() throws Exception {
        var outputs =
                TaskOutputs.read(
                        file("scan_id=1\r\n\nurl=https://x/?a=b&c=d\nscan_id=2\n"),
                        List.of("scan_id", "url"));
        assertThat(outputs)
                .containsEntry("scan_id", "2")
                .containsEntry("url", "https://x/?a=b&c=d");
    }

    @Test
    void acceptsAnEmptyFileWhenNothingIsDeclared() throws Exception {
        assertThat(TaskOutputs.read(file(""), List.of())).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidFiles")
    void rejects(String description, String content, List<String> declared, String message)
            throws IOException {
        var file = file(content);
        assertThatThrownBy(() -> TaskOutputs.read(file, declared))
                .isInstanceOf(TaskOutputs.Invalid.class)
                .hasMessageContaining(message);
    }

    static Stream<Arguments> invalidFiles() {
        return Stream.of(
                arguments("line without separator", "scan_id\n", List.of("scan_id"), "key=value"),
                arguments("empty key", "=1\n", List.of("scan_id"), "Output line 1"),
                arguments("key outside the pattern", "Scan=1\n", List.of("scan"), "must match"),
                arguments(
                        "key too long",
                        "a".repeat(65) + "=1\n",
                        List.of("a".repeat(65)),
                        "exceeds 64"),
                arguments("undeclared key", "other=1\n", List.of("scan_id"), "not declared: other"),
                arguments("missing declared key", "a=1\n", List.of("a", "b"), "not produced: b"),
                arguments(
                        "oversized value",
                        "a=" + "x".repeat(TaskOutputs.MAX_VALUE_BYTES + 1) + "\n",
                        List.of("a"),
                        "exceeds"));
    }

    @Test
    void rejectsInvalidUtf8AndNeverEchoesValues() throws IOException {
        var binary = Files.write(directory.resolve("bin.env"), new byte[] {'a', '=', (byte) 0xff});
        assertThatThrownBy(() -> TaskOutputs.read(binary, List.of("a")))
                .hasMessageContaining("UTF-8");
        var secret = file("other=top-secret\n");
        assertThatThrownBy(() -> TaskOutputs.read(secret, List.of("a")))
                .hasMessageNotContaining("top-secret");
    }
}
