package io.github.devpulse.bash;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.core.dag.DagRun;
import io.github.devpulse.core.dag.DagWorkflow;
import io.github.devpulse.core.dag.TaskKey;
import io.github.devpulse.core.dag.TaskOptions;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

public class BashTaskAdapterTest {
    private static io.github.devpulse.core.dag.DagTask<BashResult> bind(
            BashExecutor executor, Path directory, TaskHistory history, BashTaskDefinition task) {
        return context -> {
            try (var log =
                    history == null ? TaskLog.discard() : history.openLog(task.name(), false)) {
                return executor.execute(
                        new BashExecutor.Request(
                                task.name(),
                                task.command(),
                                directory,
                                java.util.Map.of(),
                                Duration.ofSeconds(10),
                                directory.resolve("outputs"),
                                List.of()),
                        log);
            }
        };
    }

    @Test
    void writesTranscriptAndEventsToSeparateFiles(@TempDir Path directory) throws Exception {
        var bash = BashShell.discover();
        var history = new RecordingHistory(directory);
        var output = new StringWriter();
        var key = TaskKey.of("build", BashResult.class);
        var options = new TaskOptions(1, Duration.ZERO, Duration.ofSeconds(10));

        try (var out = new PrintWriter(output)) {
            var executor = new BashExecutor(bash, out);
            var workflow =
                    DagWorkflow.builder()
                            .task(
                                    key,
                                    bind(
                                            executor,
                                            directory,
                                            history,
                                            new BashTaskDefinition(
                                                    "build", "printf 'hello\\n'", List.of())),
                                    options)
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
        var key = TaskKey.of("execute", BashResult.class);
        var options = new TaskOptions(1, Duration.ZERO, Duration.ofSeconds(10));

        try (var out = new PrintWriter(output)) {
            var executor = new BashExecutor(bash, out);
            var workflow =
                    DagWorkflow.builder()
                            .task(
                                    key,
                                    bind(
                                            executor,
                                            directory,
                                            null,
                                            new BashTaskDefinition(
                                                    "execute",
                                                    """
                                                    set -euo pipefail
                                                    IFS= read -r message < input.txt
                                                    printf '%s\\n' "$message"
                                                    printf 'stderr message\\n' >&2
                                                    printf '%s' "$message" > result.txt
                                                    printf 'last line without newline'
                                                    """,
                                                    List.of())),
                                    options)
                            .build();

            var result = workflow.newRun(1).execute();

            assertThat(result.state()).isEqualTo(DagRun.RunState.SUCCESS);
            assertThat(result.task(key).state()).isEqualTo(DagRun.NodeState.SUCCESS);
            assertThat(result.task(key).error()).isNull();
            assertThat(result.result(key).exitCode()).isZero();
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
}
