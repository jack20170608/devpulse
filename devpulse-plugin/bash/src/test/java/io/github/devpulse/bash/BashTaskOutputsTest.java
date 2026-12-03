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
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Outputs flow to direct dependents as environment variables and are never evaluated by Bash. */
class BashTaskOutputsTest {
    private static final TaskOptions ONCE =
            new TaskOptions(1, Duration.ZERO, Duration.ofSeconds(20));

    @TempDir Path directory;

    private static BashTaskDefinition task(
            String name,
            String command,
            List<String> needs,
            List<String> outputs,
            Map<String, TaskInput> inputs) {
        return new BashTaskDefinition(name, command, needs, null, outputs, inputs, ONCE);
    }

    private DagRun.Result run(TaskOptions options, BashTaskDefinition... tasks) throws Exception {
        try (var out = new PrintWriter(new StringWriter())) {
            var adapter = new BashTaskAdapter(BashShell.discover(), directory, out);
            var workflow = DagWorkflow.builder();
            for (var task : tasks) {
                workflow.task(
                        TaskKey.of(task.name(), BashResult.class),
                        task.needs().stream()
                                .<TaskKey<?>>map(need -> TaskKey.of(need, BashResult.class))
                                .toList(),
                        adapter.task(task),
                        options);
            }
            return workflow.build().newRun(2).execute();
        }
    }

    @Test
    void passesAnOutputDownstreamWithoutEvaluatingIt() throws Exception {
        var hostile = "$(touch pwned-a); `touch pwned-b`; touch pwned-c";
        Files.writeString(directory.resolve("payload.txt"), "id=" + hostile + "\n");
        var result =
                run(
                        ONCE,
                        task(
                                "scan",
                                "cat payload.txt >> \"$DEVPULSE_OUTPUT\"",
                                List.of(),
                                List.of("id"),
                                Map.of()),
                        task(
                                "use",
                                "printf '%s' \"$SCAN_ID\" > seen.txt; printf '%s' \"$MODE\" > mode.txt",
                                List.of("scan"),
                                List.of(),
                                Map.of(
                                        "SCAN_ID", new TaskInput.OutputRef("scan", "id"),
                                        "MODE", new TaskInput.Literal("$(touch pwned-d)"))));

        assertThat(result.state()).isEqualTo(DagRun.RunState.SUCCESS);
        assertThat(Files.readString(directory.resolve("seen.txt"))).isEqualTo(hostile);
        assertThat(Files.readString(directory.resolve("mode.txt"))).isEqualTo("$(touch pwned-d)");
        try (var files = Files.list(directory)) {
            assertThat(files.map(file -> file.getFileName().toString()))
                    .noneMatch(name -> name.startsWith("pwned"));
        }
        assertThat(result.result(TaskKey.of("scan", BashResult.class)).outputs())
                .containsEntry("id", hostile);
    }

    @Test
    void failsTheTaskAndSkipsDependentsWhenTheContractIsBroken() throws Exception {
        var result =
                run(
                        ONCE,
                        task(
                                "scan",
                                "echo other=1 >> \"$DEVPULSE_OUTPUT\"",
                                List.of(),
                                List.of("id"),
                                Map.of()),
                        task("use", "true", List.of("scan"), List.of(), Map.of()));

        var scan = result.task(TaskKey.of("scan", BashResult.class));
        assertThat(scan.state()).isEqualTo(DagRun.NodeState.FAILED);
        assertThat(scan.error()).isInstanceOf(TaskOutputs.Invalid.class);
        assertThat(result.task(TaskKey.of("use", BashResult.class)).state())
                .isEqualTo(DagRun.NodeState.SKIPPED);
    }

    @Test
    void retriesWithAFreshOutputFile() throws Exception {
        var flaky =
                """
                if [ ! -e attempted ]; then
                  touch attempted
                  echo id=stale >> "$DEVPULSE_OUTPUT"
                  exit 7
                fi
                echo id=fresh >> "$DEVPULSE_OUTPUT"
                """;
        var result =
                run(
                        new TaskOptions(2, Duration.ZERO, Duration.ofSeconds(20)),
                        task("scan", flaky, List.of(), List.of("id"), Map.of()));

        var key = TaskKey.of("scan", BashResult.class);
        assertThat(result.task(key).attempts()).isEqualTo(2);
        assertThat(result.result(key).outputs()).containsExactly(Map.entry("id", "fresh"));
    }
}
