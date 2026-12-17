package io.github.devpulse.execution.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.bash.BashShell;
import io.github.devpulse.bash.DaemonManager;
import io.github.devpulse.bash.TaskHistory;
import io.github.devpulse.core.dag.DagDaemon;
import io.github.devpulse.core.dag.DagRun;
import io.github.devpulse.execution.RunHistory;
import io.github.devpulse.execution.RunService;
import io.github.devpulse.storage.jdbi.JdbiRunStore;
import java.io.PrintWriter;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class WorkflowLifecycleTest {
    @TempDir Path workspace;

    private WorkflowPlan plan(String yaml) throws Exception {
        return WorkflowConfiguration.load(workspace, Path.of("flow.yaml"), yaml).plan();
    }

    private DagRun run(WorkflowPlan plan, TaskHistory history) throws Exception {
        return RunService.newRun(
                plan,
                BashShell.discover(),
                workspace,
                new PrintWriter(Writer.nullWriter()),
                history,
                1,
                event -> {});
    }

    @Test
    void skippedDaemonHasNoHandleOrHealthAndStillReleasesDependents() throws Exception {
        var plan =
                plan(
                        """
                        tasks:
                          - id: service
                            daemon: {run: start, ready: {cmd: check}}
                            when: false
                            register: service
                          - {id: check, needs: [service], assert: {that: service.skipped}}
                        """);
        var run = run(plan, null).execute();
        assertThat(run.state()).isEqualTo(DagRun.RunState.SUCCESS);
        assertThat(run.daemons()).isEmpty();
        assertThat(run.result(WorkflowPlan.key("service")).attempts()).isZero();
    }

    @Test
    void readinessPublishesResultAndReleasesTheSlotWithoutStoppingTheService() throws Exception {
        var plan =
                plan(
                        """
                        tasks:
                          - id: service
                            daemon:
                              run: exec sleep 30
                              ready: {cmd: 'true', timeout: 10s}
                            register: service
                          - id: use
                            needs: [service]
                            when: not service.skipped
                            shell: echo "{{ item }}"
                            loop: [one, two]
                            retries: 2
                            until: result.attempts == 2
                        """);
        try (var store = JdbiRunStore.open(workspace.resolve("central"))) {
            store.migrate();
            var history = new RunHistory(workspace, store);
            try (var writer = history.begin("flow", plan.graph(), 1)) {
                var id = writer.taskId("service");
                try {
                    var result = run(plan, writer).execute();
                    assertThat(result.state()).isEqualTo(DagRun.RunState.SUCCESS);
                    assertThat(result.daemon(WorkflowPlan.key("service")).health())
                            .isEqualTo(DagDaemon.Health.READY);
                    assertThat(
                                    DaemonManager.mayBeRunning(
                                            store.daemons(writer.id(), id).getFirst()))
                            .isTrue();
                    var logs = writer.directory().resolve("logs");
                    assertThat(Files.readAllLines(logs.resolve(writer.taskId("use") + ".log")))
                            .containsExactly("one", "one", "two", "two");
                    assertThat(Files.readString(logs.resolve(writer.taskId("use") + ".events.log")))
                            .contains("item=1 attempt=1", "item=2 attempt=2");
                    try (var files = Files.list(writer.directory().resolve("outputs"))) {
                        assertThat(files).hasSize(4);
                    }
                } finally {
                    if (DaemonManager.recorded(store, writer.directory(), id)) {
                        DaemonManager.stop(store, writer.directory(), id);
                    }
                }
                assertThat(DaemonManager.mayBeRunning(store.daemons(writer.id(), id).getFirst()))
                        .isFalse();
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"exec sleep 30", "exit 7"})
    void cancelsBothRunningBashAndRetryDelay(String command) throws Exception {
        var plan =
                plan(
                        """
                        tasks:
                          - id: work
                            shell: echo run >> trace; %s
                            retries: 3
                            delay: 30s
                          - {id: child, needs: [work], shell: touch unexpected}
                        """
                                .formatted(command));
        var run = run(plan, null);
        var trace = workspace.resolve("trace");
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var future = pool.submit(run::execute);
            try {
                var deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while ((!Files.exists(trace) || Files.size(trace) == 0)
                        && System.nanoTime() < deadline) Thread.sleep(10);
                assertThat(Files.readAllLines(trace)).containsExactly("run");
                run.cancel();
                var result = future.get(5, TimeUnit.SECONDS);
                assertThat(result.state()).isEqualTo(DagRun.RunState.CANCELLED);
                assertThat(Files.readAllLines(trace)).containsExactly("run");
                assertThat(workspace.resolve("unexpected")).doesNotExist();
            } finally {
                run.cancel();
            }
        }
    }
}
