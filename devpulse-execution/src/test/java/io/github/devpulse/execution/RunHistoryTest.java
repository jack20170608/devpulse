package io.github.devpulse.execution;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.storage.jdbi.JdbiRunStore;
import io.github.devpulse.storage.model.RunRecord;
import io.github.devpulse.storage.model.TaskRecord;
import io.github.devpulse.storage.model.WorkspaceRecord;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Guards the history reads: callers that show only the latest run must not pay for observing the
 * whole history, and a full listing must still return every run with its tasks in one pass.
 */
class RunHistoryTest {
    private static final Instant BASE = Instant.parse("2026-11-20T00:00:00Z");
    @TempDir Path workspace;
    private JdbiRunStore store;

    @BeforeEach
    void openStore() throws IOException {
        store = JdbiRunStore.open(workspace.resolve("central"));
        store.migrate();
    }

    @AfterEach
    void closeStore() throws IOException {
        store.close();
    }

    @Test
    void latestIsEmptyWhenNoRunWasRecorded() throws IOException {
        Files.createDirectories(workspace.resolve(".devpulse"));

        assertThat(new RunHistory(workspace, store).latest()).isEmpty();
    }

    @Test
    void latestReturnsTheNewestRun() throws IOException {
        record(workspace, "older", BASE, List.of());
        record(workspace, "newer", BASE.plusSeconds(60), List.of());

        var latest = new RunHistory(workspace, store).latest();

        assertThat(latest).isPresent();
        assertThat(latest.orElseThrow().snapshot().id()).isEqualTo("newer");
    }

    @Test
    void listReturnsEveryRunNewestFirstWithItsTasks() throws IOException {
        record(workspace, "older", BASE, List.of(task("older", "build", List.of())));
        record(
                workspace,
                "newer",
                BASE.plusSeconds(60),
                List.of(
                        task("newer", "build", List.of()),
                        task("newer", "test", List.of("build"))));

        var list = new RunHistory(workspace, store).list();

        assertThat(list).extracting(item -> item.snapshot().id()).containsExactly("newer", "older");
        assertThat(list.getFirst().snapshot().tasks())
                .anySatisfy(state -> assertThat(state.needs()).containsExactly("build"));
        assertThat(list.getFirst().snapshot().tasks()).hasSize(2);
    }

    private static TaskRecord task(String runId, String name, List<String> needs) {
        return new TaskRecord(
                runId,
                name,
                name + "-id",
                0,
                "fp-" + name,
                "SUCCESS",
                0,
                null,
                null,
                BASE,
                BASE.plusSeconds(1),
                "logs/" + name + ".log",
                null,
                null,
                null,
                needs);
    }

    private void record(Path workspace, String id, Instant startedAt, List<TaskRecord> tasks)
            throws IOException {
        Files.createDirectories(workspace.resolve(".devpulse"));
        var workspaceId = new RunHistory(workspace, store).workspaceId();
        store.begin(
                new WorkspaceRecord(
                        workspaceId, workspace.toString(), "workspace", startedAt, startedAt),
                new RunRecord(
                        id,
                        workspaceId,
                        "dev",
                        1,
                        "SUCCESS",
                        null,
                        startedAt,
                        startedAt,
                        startedAt.plusSeconds(1),
                        1234L,
                        startedAt,
                        null,
                        "/bin/bash",
                        "0.1.5",
                        null),
                tasks);
    }
}
