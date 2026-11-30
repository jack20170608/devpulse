package io.github.devpulse.storage;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.storage.jdbi.JdbiRunStore;
import io.github.devpulse.storage.model.RunRecord;
import io.github.devpulse.storage.model.WorkspaceRecord;
import io.github.devpulse.storage.schema.Schema;
import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/**
 * Guards the pooled factory: the server path borrows connections from a pool and has to release
 * them, which the direct (CLI) path never does.
 */
class RunStorePoolingTest {
    private static final Instant BASE = Instant.parse("2026-11-25T00:00:00Z");
    private static final WorkspaceRecord WORKSPACE =
            new WorkspaceRecord("proj", "/proj", "proj", BASE, BASE);

    @Test
    void pooledStoreReadsAndWritesLikeTheDirectOne() throws IOException {
        try (var store = JdbiRunStore.pooled(memoryUrl())) {
            store.migrate();
            store.begin(WORKSPACE, run("r1"), List.of());

            assertThat(store.schemaVersion()).isEqualTo(Schema.VERSION);
            assertThat(store.run("r1")).isPresent();
            assertThat(store.runs(null, 10)).extracting(RunRecord::id).containsExactly("r1");
        }
    }

    @Test
    void pooledStoreServesConcurrentReaders() throws Exception {
        try (var store = JdbiRunStore.pooled(memoryUrl());
                var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            store.migrate();
            store.begin(WORKSPACE, run("r1"), List.of());

            List<Callable<Integer>> reads =
                    IntStream.range(0, 16)
                            .<Callable<Integer>>mapToObj(index -> store::schemaVersion)
                            .toList();

            for (var result : executor.invokeAll(reads)) {
                assertThat(result.get()).isEqualTo(Schema.VERSION);
            }
        }
    }

    private static String memoryUrl() {
        return "jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1";
    }

    private static RunRecord run(String id) {
        var started = Instant.parse("2026-11-25T00:00:00Z");
        return new RunRecord(
                id,
                WORKSPACE.id(),
                "dev",
                1,
                "SUCCESS",
                null,
                started,
                started,
                started.plusSeconds(1),
                1L,
                started,
                null,
                "/bin/bash",
                "0.1.5",
                null);
    }
}
