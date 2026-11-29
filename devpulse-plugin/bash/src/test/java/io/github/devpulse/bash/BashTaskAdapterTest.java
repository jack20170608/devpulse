package io.github.devpulse.bash;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.core.dag.DagRun;
import io.github.devpulse.core.dag.DagWorkflow;
import io.github.devpulse.core.dag.TaskKey;
import io.github.devpulse.core.dag.TaskOptions;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

public class BashTaskAdapterTest {

    @Test
    void writesTranscriptAndEventsToSeparateFiles(@TempDir Path directory) throws Exception {
        var bash = BashShell.discover();
        var history = new RecordingHistory(directory);
        var output = new StringWriter();
        var key = TaskKey.of("build", Integer.class);
        var options = new TaskOptions(1, Duration.ZERO, Duration.ofSeconds(10));

        try (var out = new PrintWriter(output)) {
            var adapter = new BashTaskAdapter(bash, directory, out, history);
            var workflow =
                    DagWorkflow.builder()
                            .task(key, adapter.task("printf 'hello\\n'"), options)
                            .build();

            assertThat(workflow.newRun(1).execute().state()).isEqualTo(DagRun.RunState.SUCCESS);
        }

        assertThat(Files.readString(directory.resolve("build.log"))).isEqualTo("hello\n");
        var events = Files.readString(directory.resolve("build.events.log"));
        assertThat(events).contains("INFO Started.").contains("INFO Finished with exit code 0.");
        assertThat(events).doesNotContain("hello");
    }

    @Test
    void testExecute(@TempDir Path directory) throws Exception {
        var bash = BashShell.discover();
        Files.writeString(directory.resolve("input.txt"), "hello bash\n");
        var output = new StringWriter();
        var key = TaskKey.of("execute", Integer.class);
        var options = new TaskOptions(1, Duration.ZERO, Duration.ofSeconds(10));

        try (var out = new PrintWriter(output)) {
            var adapter = new BashTaskAdapter(bash, directory, out);
            var workflow =
                    DagWorkflow.builder()
                            .task(
                                    key,
                                    adapter.task(
                                            """
                                            set -euo pipefail
                                            IFS= read -r message < input.txt
                                            printf '%s\\n' "$message"
                                            printf 'stderr message\\n' >&2
                                            printf '%s' "$message" > result.txt
                                            printf 'last line without newline'
                                            """),
                                    options)
                            .build();

            var result = workflow.newRun(1).execute();

            assertThat(result.state()).isEqualTo(DagRun.RunState.SUCCESS);
            assertThat(result.task(key).state()).isEqualTo(DagRun.NodeState.SUCCESS);
            assertThat(result.task(key).error()).isNull();
            assertThat(result.result(key)).isZero();
        }

        assertThat(Files.readString(directory.resolve("result.txt"))).isEqualTo("hello bash");
        assertThat(output.toString())
                .contains(
                        "[execute] Started.",
                        "[execute] hello bash",
                        "[execute] stderr message",
                        "[execute] last line without newline",
                        "[execute] Finished with exit code 0.");
    }

    /** A history that writes the two task streams into the test directory. */
    private static final class RecordingHistory implements TaskHistory {
        private final Path directory;

        private RecordingHistory(Path directory) {
            this.directory = directory;
        }

        @Override
        public String id() {
            return "run";
        }

        @Override
        public Path directory() {
            return directory;
        }

        @Override
        public String taskId(String name) {
            return name;
        }

        @Override
        public void started(String name) {}

        @Override
        public TaskLog openLog(String name, boolean append) throws IOException {
            var raw =
                    Files.newBufferedWriter(
                            directory.resolve(name + ".log"),
                            StandardCharsets.UTF_8,
                            StandardOpenOption.CREATE,
                            StandardOpenOption.TRUNCATE_EXISTING);
            var events =
                    Files.newBufferedWriter(
                            directory.resolve(name + ".events.log"),
                            StandardCharsets.UTF_8,
                            StandardOpenOption.CREATE,
                            StandardOpenOption.TRUNCATE_EXISTING);
            return new TaskLog() {
                @Override
                public BufferedWriter transcript() {
                    return raw;
                }

                @Override
                public void event(String level, String message) throws IOException {
                    events.write(level + " " + message + "\n");
                    events.flush();
                }

                @Override
                public void close() throws IOException {
                    raw.close();
                    events.close();
                }
            };
        }

        @Override
        public void processExited(String name, int exitCode) {}
    }
}
