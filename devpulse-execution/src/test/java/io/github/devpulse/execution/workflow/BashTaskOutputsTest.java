package io.github.devpulse.execution.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.bash.BashShell;
import io.github.devpulse.bash.TaskOutputs;
import io.github.devpulse.core.dag.DagRun;
import io.github.devpulse.execution.RunService;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Outputs flow to direct dependents as environment variables and are never evaluated by Bash. */
class BashTaskOutputsTest {
    @TempDir Path directory;

    private DagRun.Result run(String yaml) throws Exception {
        try (var out = new PrintWriter(new StringWriter())) {
            var plan = WorkflowConfiguration.load(directory, Path.of("outputs.yaml"), yaml).plan();
            return RunService.newRun(
                            plan, BashShell.discover(), directory, out, null, 2, event -> {})
                    .execute();
        }
    }

    @Test
    void passesAnOutputDownstreamWithoutEvaluatingIt() throws Exception {
        var hostile = "$(touch pwned-a); `touch pwned-b`; touch pwned-c";
        Files.writeString(directory.resolve("payload.txt"), "id=" + hostile + "\n");
        var result =
                run(
                        """
                        tasks:
                          - id: scan
                            shell: cat payload.txt >> "$DEVPULSE_OUTPUT"
                            outputs: [id]
                            register: scan
                          - id: use
                            needs: [scan]
                            environment:
                              SCAN_ID: "{{ scan.outputs.id }}"
                              MODE: $(touch pwned-d)
                            shell: printf '%s' "$SCAN_ID" > seen.txt; printf '%s' "$MODE" > mode.txt
                        """);

        assertThat(result.state()).isEqualTo(DagRun.RunState.SUCCESS);
        assertThat(Files.readString(directory.resolve("seen.txt"))).isEqualTo(hostile);
        assertThat(Files.readString(directory.resolve("mode.txt"))).isEqualTo("$(touch pwned-d)");
        try (var files = Files.list(directory)) {
            assertThat(files.map(file -> file.getFileName().toString()))
                    .noneMatch(name -> name.startsWith("pwned"));
        }
        assertThat(result.result(WorkflowPlan.key("scan")).outputs()).containsEntry("id", hostile);
    }

    @Test
    void failsTheTaskAndSkipsDependentsWhenTheContractIsBroken() throws Exception {
        var result =
                run(
                        """
                        tasks:
                          - id: scan
                            shell: echo other=1 >> "$DEVPULSE_OUTPUT"
                            outputs: [id]
                          - {id: use, needs: [scan], shell: 'true'}
                        """);

        var scan = result.task(WorkflowPlan.key("scan"));
        assertThat(scan.state()).isEqualTo(DagRun.NodeState.FAILED);
        assertThat(scan.error())
                .isInstanceOf(TaskRuntime.Failure.class)
                .hasCauseInstanceOf(TaskOutputs.Invalid.class);
        assertThat(result.task(WorkflowPlan.key("use")).state())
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
                        "tasks:\n  - id: scan\n    retries: 2\n    timeout: 20s\n    outputs: [id]\n    shell: |\n"
                                + flaky.indent(6));

        var key = WorkflowPlan.key("scan");
        assertThat(result.result(key).attempts()).isEqualTo(2);
        assertThat(result.task(key).attempts()).isOne();
        assertThat(result.result(key).outputs()).containsExactly(Map.entry("id", "fresh"));
    }
}
