package io.github.devpulse.server;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.bash.BashShell;
import io.github.devpulse.execution.RunHistory;
import io.github.devpulse.execution.RunService;
import io.github.devpulse.execution.workflow.TaskResult;
import io.github.devpulse.execution.workflow.WorkflowConfiguration;
import io.github.devpulse.execution.workflow.WorkflowPlan;
import io.github.devpulse.storage.jdbi.JdbiRunStore;
import java.io.PrintWriter;
import java.io.Writer;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RunReuseTest {
    private static final String YAML =
            """
            vars: {tag: v1}
            tasks:
              - id: batch
                name: Initial
                loop: [1, 2]
                when: item == 1
                shell: printf '{{ tag }}'
                register: builds
              - {id: middle, needs: [batch], debug: ok}
              - id: inspect
                needs: [middle]
                loop: "{{ builds.results }}"
                assert: {that: "item.skipped or item.stdout == 'v1'"}
              - {id: unrelated, debug: ok}
            """;

    @TempDir Path root;

    private WorkflowPlan plan(String yaml) throws Exception {
        return WorkflowConfiguration.load(root, Path.of("flow.yaml"), yaml).plan();
    }

    private RunService.Outcome execute(
            JdbiRunStore store, BashShell bash, WorkflowPlan plan, RunService.Reuse reuse)
            throws Exception {
        return RunService.execute(
                bash,
                root,
                "flow",
                null,
                plan,
                2,
                new PrintWriter(Writer.nullWriter()),
                id -> {},
                root.resolve("runs"),
                store,
                reuse);
    }

    @Test
    void restoresLoopRegistersAndInvalidatesOnlyAffectedDescendants() throws Exception {
        try (var store = JdbiRunStore.open(root.resolve("central"))) {
            store.migrate();
            var history = new RunHistory(root, root.resolve("runs"), store);
            var bash = BashShell.discover();
            var run = execute(store, bash, plan(YAML), RunService.Reuse.NONE);
            assertThat(run.result().succeeded()).isEqualTo(4);
            var parent = history.get(run.runId()).snapshot();
            var manifest = history.plan(run.runId());
            var updated =
                    plan(
                            YAML.replace("Initial", "Renamed")
                                    .replace(
                                            "item.skipped or", "item.skipped or item.rc == 0 and"));
            var decision = RunRetry.plan(parent, manifest, updated, bash.executable(), false);
            assertThat(decision.rerun()).containsExactly("inspect");
            var child = execute(store, bash, updated, RunRetry.results(parent, decision));
            assertThat(child.result().succeeded()).isEqualTo(4);
            var batch =
                    history.get(child.runId()).snapshot().tasks().stream()
                            .filter(t -> t.name().equals("batch"))
                            .findFirst()
                            .orElseThrow();
            assertThat(batch.result().results())
                    .extracting(TaskResult::attempts)
                    .containsExactly(1, 0);
            assertThat(batch.displayName()).isEqualTo("Renamed");

            var changed =
                    RunRetry.plan(
                            parent,
                            manifest,
                            plan(YAML.replace("tag: v1", "tag: v2")),
                            bash.executable(),
                            false);
            assertThat(changed.reuse()).containsExactly("unrelated");
            assertThat(changed.reasons())
                    .containsEntry("batch", "fingerprint changed")
                    .containsEntry("inspect", "descendant of middle");

            var incomplete =
                    history.list().stream()
                            .filter(r -> r.snapshot().id().equals(parent.id()))
                            .findFirst()
                            .orElseThrow()
                            .snapshot();
            assertThat(
                            RunRetry.plan(
                                            incomplete,
                                            manifest,
                                            plan(YAML),
                                            bash.executable(),
                                            false)
                                    .reuse())
                    .isEmpty();
        }
    }

    @Test
    void recordsTagSelectionInTheManifest() throws Exception {
        var yaml =
                """
                tasks:
                  - {id: one, tags: [one], debug: one}
                  - {id: two, tags: [two], debug: two}
                """;
        try (var store = JdbiRunStore.open(root.resolve("central"))) {
            store.migrate();
            var history = new RunHistory(root, root.resolve("runs"), store);
            var plan = plan(yaml).select(java.util.List.of("one"), java.util.List.of());
            var run = execute(store, BashShell.discover(), plan, RunService.Reuse.NONE);
            var manifest = history.plan(run.runId());
            assertThat(manifest.tags()).containsExactly("one");
            assertThat(manifest.nodes()).containsOnlyKeys("one");
        }
    }
}
