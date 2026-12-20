package io.github.devpulse.execution.workflow.integration;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.execution.RunHistory;
import io.github.devpulse.execution.RunService;
import io.github.devpulse.execution.WorkflowRun;
import io.github.devpulse.execution.workflow.TaskResult;
import io.github.devpulse.storage.jdbi.JdbiRunStore;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class DaemonHealthIntegrationTest extends WorkflowComponentSupport {
    @Test
    void losingAReadyDaemonCancelsActiveDependentsAndSkipsTheRest() throws Exception {
        Files.writeString(workspace.resolve("ready-marker"), "x");
        var plan = plan(yaml("daemon/lost-health.yaml"));
        var runs = workspace.resolve(".devpulse").resolve("runs");
        ProcessHandle daemon = null;
        try (var store = JdbiRunStore.open(workspace.resolve("central"));
                var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            store.migrate();
            var future =
                    pool.submit(() ->
                            RunService.execute(
                                    shell(),
                                    workspace,
                                    "flow",
                                    null,
                                    plan,
                                    4,
                                    new PrintWriter(new StringWriter()),
                                    this::trackCleanup,
                                    runs,
                                    store,
                                    RunService.Reuse.NONE));
            try {
                awaitFile(workspace.resolve("service.pid"));
                awaitFile(workspace.resolve("dependent-started"));
                var pid = Long.parseLong(Files.readString(workspace.resolve("service.pid")).trim());
                daemon = ProcessHandle.of(pid).orElseThrow();
                daemon.destroyForcibly();

                var outcome = future.get(15, TimeUnit.SECONDS);
                assertThat(outcome.result().state()).isEqualTo(RunHistory.State.FAILED);
                assertThat(outcome.result().daemons()).isEqualTo(WorkflowRun.DaemonOutcome.LOST);
                var snapshot =
                        new RunHistory(workspace, runs, store).get(outcome.runId()).snapshot();
                var dependent = task(snapshot, "dependent");
                assertThat(dependent.state()).isEqualTo(RunHistory.State.CANCELLED);
                var after = task(snapshot, "after");
                assertThat(after.state()).isEqualTo(RunHistory.State.SKIPPED);
                assertThat(after.skipReason()).isEqualTo(TaskResult.SkipReason.DEPENDENCY_FAILED);
            } finally {
                if (daemon != null && daemon.isAlive()) daemon.destroyForcibly();
                if (!future.isDone()) future.cancel(true);
            }
        }
    }

    private static void awaitFile(Path file) throws InterruptedException {
        var deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (!Files.exists(file) && System.nanoTime() < deadline) Thread.sleep(20);
        assertThat(Files.exists(file)).as("expected %s", file.getFileName()).isTrue();
    }

    private static RunHistory.TaskState task(RunHistory.Snapshot snapshot, String name) {
        return snapshot.tasks().stream()
                .filter(task -> task.name().equals(name))
                .findFirst()
                .orElseThrow();
    }
}
