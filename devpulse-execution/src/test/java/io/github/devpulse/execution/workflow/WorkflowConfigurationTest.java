package io.github.devpulse.execution.workflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.typesafe.config.ConfigException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class WorkflowConfigurationTest {
    @TempDir Path directory;

    private WorkflowConfiguration load(String task) throws IOException {
        return WorkflowConfiguration.load(
                directory,
                Path.of("flow.yaml"),
                "tasks:\n  - id: check\n    " + task.replace("\n", "\n    "));
    }

    @Test
    void rejectsADirectoryEvenForInlineContent() {
        assertThatThrownBy(() -> WorkflowConfiguration.load(directory, directory, "tasks: []"))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("workflow file");
    }

    @Test
    void plansTheDocumentedReleaseExample() throws IOException {
        var design = Files.readString(Path.of("../docs/design/workflow-language.md"));
        var example = design.split("### 8\\. ")[1].split("```yaml\\R")[1].split("```")[0];
        var file = Files.writeString(directory.resolve("release.yaml"), example);
        var config = WorkflowConfiguration.load(directory, file);
        var plan = config.plan();
        assertThat(config.workflowId()).isEqualTo("release");
        assertThat(plan.tasks())
                .extracting(TaskDefinition::id)
                .containsExactly("prepare", "build", "test", "check");
        assertThat(plan.task("build").delay()).isEqualTo(Duration.ofSeconds(5));
        var test = plan.task("test");
        var scope = VariableScope.of(config.vars());
        var items = test.loop().items(scope);
        assertThat(test.name().text(scope.forItem(items, 1))).isEqualTo("Test web");
        var prepare = (TaskAction.Shell) plan.task("prepare").action();
        assertThat(prepare.environment().get("VERSION").text(scope)).isEqualTo("1.2.3");
        assertThat(prepare.script().text(scope)).contains("$VERSION", "$DEVPULSE_OUTPUT");
    }

    @Test
    void parsesDaemonAndKeepsItsOwnTimeouts() throws IOException {
        var task =
                load("daemon:\n  run: start\n  ready: {cmd: check, interval: 200ms}\nwhen: false")
                        .plan()
                        .task("check");
        var action = (TaskAction.Daemon) task.action();
        assertThat(action.options().checkInterval()).isEqualTo(Duration.ofMillis(200));
        assertThat(task.when().test(VariableScope.of(task.vars()))).isFalse();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {"debug: ok", "fail: {msg: error}", "assert: {that: true}", "shell: check"})
    void allBatchActionsAcceptRetriesAndZeroDelay(String action) throws IOException {
        var task =
                load(action + "\nretries: 2\ndelay: 0s\nuntil: not result.failed")
                        .plan()
                        .task("check");
        assertThat(task.delay()).isEqualTo(Duration.ZERO);
        assertThat(task.retries()).isEqualTo(2);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "kind: bash\nspec: {run: check}",
                "spec: {run: check}",
                "shell: ok\nenv: {}",
                "shell: ok\nretry: {}",
                "name: missing",
                "debug: ok\nfail: no",
                "assert: {that: [true]}",
                "debug: {msg: ok, extra: 1}",
                "fail: {msg: null}",
                "daemon: {run: ok}",
                "daemon: {run: ok, ready: {cmd: check}}\nloop: []",
                "daemon: {run: ok, ready: {cmd: check}}\ndelay: 0s",
                "daemon: {run: ok, ready: {cmd: check}}\nno_log: true",
                "meta: stop",
                "meta: noop\nretries: 2",
                "assert: {that: true}\nfailed_when: true",
                "debug: ok\ntimeout: 1s",
                "fail: no\noutputs: [value]",
                "shell: ok\nfailed_when: false",
                "shell: ok\nfailed_when: 'false'",
                "shell: ok\ntimeout: 0s",
                "shell: ok\ndelay: -1s",
                "shell: ok\nretries: 0",
                "shell: ok\nretries: 2.5",
                "shell: ok\noutputs: [name, name]",
                "shell: ok\nenvironment: {DEVPULSE_OUTPUT: bad}",
                "shell: ok\nregister: item",
                "debug: ok\nvars: {result: shadow}",
                "shell: ok\nenvironment: {X: '${needs.old.outputs.x}'}"
            })
    void rejectsInvalidConfigurationsAtTheSource(String task) {
        assertThatThrownBy(() -> load(task))
                .isInstanceOf(ConfigException.BadValue.class)
                .hasMessageContaining("flow.yaml")
                .hasMessageContaining("tasks[0]");
    }

    @Test
    void reportsTheExactLineAndNestedField() {
        assertThatThrownBy(() ->
                        load("daemon:\n  run: start\n  ready:\n    cmd: check\n    interval: 0s"))
                .isInstanceOfSatisfying(
                        ConfigException.BadValue.class,
                        problem -> assertThat(problem.origin().lineNumber()).isEqualTo(7))
                .hasMessageContaining("daemon.ready.interval");
    }
}
