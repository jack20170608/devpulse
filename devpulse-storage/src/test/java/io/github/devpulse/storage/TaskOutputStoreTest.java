package io.github.devpulse.storage;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.storage.jdbi.JdbiRunStore;
import io.github.devpulse.storage.model.RunRecord;
import io.github.devpulse.storage.model.TaskRecord;
import io.github.devpulse.storage.model.TaskResult;
import io.github.devpulse.storage.model.WorkspaceRecord;
import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Guards what a finished task leaves behind: its outputs, attempts, and input digest. */
class TaskOutputStoreTest {
    private static final Instant BASE = Instant.parse("2026-12-03T00:00:00Z");

    private RunStore store;

    @BeforeEach
    void open() throws IOException {
        store = JdbiRunStore.open("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        store.migrate();
        store.begin(
                new WorkspaceRecord("proj", "/tmp/proj", "proj", BASE, BASE),
                new RunRecord(
                        "r1",
                        "proj",
                        "dev",
                        4,
                        "RUNNING",
                        null,
                        BASE,
                        BASE,
                        null,
                        1L,
                        BASE,
                        null,
                        "/bin/bash",
                        "1.0",
                        null),
                List.of(
                        task("scan", "PENDING", null, null, null),
                        task("use", "PENDING", null, null, "parent")));
    }

    @AfterEach
    void close() throws IOException {
        store.close();
    }

    private static TaskRecord task(
            String name, String state, Integer attempts, String digest, String reusedFrom) {
        return new TaskRecord(
                "r1",
                name,
                name + "-id",
                0,
                "fp",
                state,
                null,
                null,
                null,
                BASE,
                null,
                "log",
                reusedFrom,
                attempts,
                digest,
                List.of());
    }

    @Test
    void replacesAndReadsOutputsPerTask() throws IOException {
        assertThat(store.outputs("r1")).isEmpty();
        store.recordOutputs("r1", "scan", Map.of("scan_id", "1", "stale", "x"));
        store.recordOutputs("r1", "scan", Map.of("scan_id", "42", "url", "$(touch pwned)"));
        store.recordOutputs("r1", "use", Map.of("verdict", "pass"));

        assertThat(store.outputs("r1"))
                .containsOnlyKeys("scan", "use")
                .containsEntry("scan", Map.of("scan_id", "42", "url", "$(touch pwned)"))
                .containsEntry("use", Map.of("verdict", "pass"));
        assertThat(store.outputs("other")).isEmpty();
    }

    @Test
    void storesAttemptsAndInputDigestWithTheTaskState() throws IOException {
        store.updateTaskState(task("use", "SUCCESS", 3, "digest-a", null));

        var use = store.tasks("r1").stream().filter(t -> t.name().equals("use")).findFirst();
        assertThat(use).get().extracting(TaskRecord::attempts).isEqualTo(3);
        assertThat(use).get().extracting(TaskRecord::inputDigest).isEqualTo("digest-a");
        assertThat(use).get().extracting(TaskRecord::reusedFrom).isEqualTo("parent");
    }

    @Test
    void reuseIndexSeparatesResultsByInputDigest() throws IOException {
        store.recordResult(new TaskResult("proj", "use", "fp", "digest-a", "r1", BASE));

        assertThat(store.successfulResult("proj", "use", "fp", "digest-a")).isPresent();
        assertThat(store.successfulResult("proj", "use", "fp", "digest-b")).isEmpty();
        assertThat(store.successfulResult("proj", "use", "fp", "")).isEmpty();
    }
}
