package io.github.devpulse.execution.workflow.integration;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.bash.BashShell;
import io.github.devpulse.bash.DaemonManager;
import io.github.devpulse.core.dag.DagRun;
import io.github.devpulse.execution.RunHistory;
import io.github.devpulse.execution.RunService;
import io.github.devpulse.execution.WorkflowRun;
import io.github.devpulse.execution.workflow.TaskResult;
import io.github.devpulse.execution.workflow.TaskRuntime;
import io.github.devpulse.execution.workflow.WorkflowConfiguration;
import io.github.devpulse.execution.workflow.WorkflowPlan;
import io.github.devpulse.storage.jdbi.JdbiRunStore;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.io.TempDir;

/** Shared fixture for the per-component workflow integration tests. */
abstract class WorkflowComponentSupport {
    private static BashShell discovered;

    @TempDir Path workspace;
    private String cleanupRun;

    record Execution(DagRun.Result result, String console) {
        TaskResult task(String id) {
            var key = WorkflowPlan.key(id);
            var node = result.task(key);
            if (node.error() instanceof TaskRuntime.Failure failure) return failure.result();
            return node.state() == DagRun.NodeState.SUCCESS ? result.result(key) : null;
        }

        DagRun.NodeResult node(String id) {
            return result.task(WorkflowPlan.key(id));
        }
    }

    record Recorded(
            String runId,
            Path runDirectory,
            WorkflowRun.Result outcome,
            RunHistory.Snapshot snapshot) {
        RunHistory.TaskState task(String id) {
            return snapshot.tasks().stream()
                    .filter(task -> task.name().equals(id))
                    .findFirst()
                    .orElseThrow();
        }
    }

    static synchronized BashShell shell() throws IOException, InterruptedException {
        if (discovered == null) discovered = BashShell.discover();
        return discovered;
    }

    static String yaml(String resource) throws IOException {
        try (InputStream stream =
                WorkflowComponentSupport.class.getResourceAsStream(
                        "/workflow-components/" + resource)) {
            assertThat(stream).as("workflow fixture %s", resource).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    WorkflowPlan plan(String yaml) throws IOException {
        var file = workspace.resolve(".workflow").resolve("flow.yaml");
        Files.createDirectories(file.getParent());
        Files.writeString(file, yaml);
        return WorkflowConfiguration.load(workspace, file).plan();
    }

    Execution run(String yaml) throws Exception {
        return run(yaml, 4);
    }

    Execution run(String yaml, int jobs) throws Exception {
        var console = new StringWriter();
        var writer = new PrintWriter(console, true);
        var result =
                RunService.newRun(plan(yaml), shell(), workspace, writer, null, jobs, event -> {})
                        .execute();
        writer.flush();
        return new Execution(result, console.toString());
    }

    Recorded runRecorded(String yaml) throws Exception {
        var runs = workspace.resolve(".devpulse").resolve("runs");
        try (var store = JdbiRunStore.open(workspace.resolve("central"))) {
            store.migrate();
            var outcome =
                    RunService.execute(
                            shell(),
                            workspace,
                            "flow",
                            null,
                            plan(yaml),
                            4,
                            new PrintWriter(new StringWriter()),
                            id -> {},
                            runs,
                            store,
                            RunService.Reuse.NONE);
            cleanupRun = outcome.runId();
            var snapshot = new RunHistory(workspace, runs, store).get(outcome.runId()).snapshot();
            return new Recorded(
                    outcome.runId(), runs.resolve(outcome.runId()), outcome.result(), snapshot);
        }
    }

    void trackCleanup(String runId) {
        cleanupRun = runId;
    }

    @AfterEach
    void stopRecordedDaemons() throws Exception {
        if (cleanupRun == null) return;
        var runDirectory = workspace.resolve(".devpulse").resolve("runs").resolve(cleanupRun);
        try (var store = JdbiRunStore.open(workspace.resolve("central"))) {
            store.migrate();
            for (var task : store.daemons(cleanupRun).keySet()) {
                DaemonManager.stop(store, runDirectory, task);
            }
        }
    }
}
