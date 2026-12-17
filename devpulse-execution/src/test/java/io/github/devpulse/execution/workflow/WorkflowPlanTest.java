package io.github.devpulse.execution.workflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.typesafe.config.ConfigException;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class WorkflowPlanTest {
    @TempDir Path directory;

    private WorkflowPlan plan(String tasks) throws IOException {
        return WorkflowConfiguration.load(
                        directory,
                        Path.of("graph.yaml"),
                        "vars: {level: global, data: shadow}\ntasks:\n" + tasks)
                .plan();
    }

    @Test
    void readsIndirectAncestorsWithoutAddingEdgesOrSharingResultsAcrossRuns() throws IOException {
        var plan =
                plan(
                        """
                        - id: report
                          needs: [left, right]
                          vars: {level: local}
                          debug: "{{ level }} {{ data.outputs.version }}"
                        - {id: left, debug: left, needs: [produce]}
                        - {id: right, debug: right}
                        - {id: produce, shell: make, outputs: [version], register: data}
                        """);
        assertThat(plan.ancestors("report")).containsExactlyInAnyOrder("left", "right", "produce");
        assertThat(plan.graph().node(WorkflowPlan.key("report")).needs())
                .containsExactly(WorkflowPlan.key("left"), WorkflowPlan.key("right"));
        var run = plan.newRegisters();
        var value =
                new TaskResult(
                        TaskOutcome.SUCCESS,
                        1,
                        "",
                        "",
                        false,
                        false,
                        1,
                        Map.of("version", "1.2"),
                        null,
                        List.of(),
                        null);
        run.publish("produce", value);
        var message = ((TaskAction.Debug) plan.task("report").action()).message();
        assertThat(message.text(run.scope("report"))).isEqualTo("local 1.2");
        assertThat(run.scope("right").resolve("level")).isEqualTo("global");
        assertThatThrownBy(() -> run.publish("produce", value))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> plan.newRegisters().scope("report"))
                .hasMessageContaining("not published");
    }

    @Test
    void publishesAnIntentionalSkip() throws IOException {
        var plan =
                plan(
                        """
                        - {id: a, debug: A, when: false, register: saved}
                        - {id: b, needs: [a], when: saved.skipped, debug: B}
                        """);
        var run = plan.newRegisters();
        run.publish("a", TaskResult.skipped(null, TaskResult.SkipReason.CONDITION_FALSE));
        assertThat(plan.task("b").when().test(run.scope("b"))).isTrue();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "- {id: a, debug: a, needs: [a]}",
                "- {id: a, debug: a, needs: [b]}",
                "- {id: a, debug: a, needs: [b]}\n- {id: b, debug: b, needs: [a]}",
                "- {id: a, debug: a}\n- {id: a, fail: b}",
                "- {id: a, debug: a, register: out}\n- {id: b, debug: b, register: out}",
                "- {id: a, shell: ok, register: own, failed_when: own.failed}",
                "- {id: a, debug: a, when: result.failed}",
                "- {id: a, debug: '{{ item }}'}",
                "- {id: a, debug: a, loop: '{{ loop.index }}'}",
                "- {id: a, shell: ok, register: data}\n- {id: b, debug: b, when: data.failed}",
                "- {id: a, shell: ok, register: data}\n- {id: b, shell: ok, args: {chdir: '{{ data.stdout }}'}}",
                "- {id: a, shell: ok, register: data}\n- {id: b, needs: [a], debug: '{{ data.outputs.bad }}'}"
            })
    void rejectsBadGraphsAndReferences(String tasks) {
        assertThatThrownBy(() -> plan(tasks))
                .isInstanceOf(ConfigException.BadValue.class)
                .hasMessageContaining("graph.yaml");
    }
}
