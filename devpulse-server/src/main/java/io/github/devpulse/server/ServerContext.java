package io.github.devpulse.server;

import io.github.devpulse.server.config.AppConfig;
import io.github.devpulse.server.opencode.OpencodeService;
import io.github.devpulse.storage.jdbi.JdbiRunStore;
import java.io.IOException;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;

/**
 * The server's composition root: opens the central store, fixes the boot identity, and hands both
 * to the resources.
 *
 * <p>It mirrors the reference application's {@code AppContext} in responsibility — one place owns
 * the dependencies and their lifecycle — without its string-keyed bean registry. The server's
 * dependency graph is a single store, so typed accessors are clearer than lookup by name, and a
 * missing dependency becomes a compile error instead of a runtime miss.
 */
public final class ServerContext implements AutoCloseable {
    private final AppConfig config;
    private final String bootId;
    private final Instant startedAt;
    private final JdbiRunStore store;
    private final RunCoordinator runs;
    private final OpencodeService opencode;
    private final CountDownLatch shutdown = new CountDownLatch(1);

    private ServerContext(AppConfig config, String bootId, Instant startedAt, JdbiRunStore store) {
        this.config = config;
        this.bootId = bootId;
        this.startedAt = startedAt;
        this.store = store;
        this.runs = new RunCoordinator(store, config);
        this.opencode = new OpencodeService(config.opencode());
    }

    /**
     * Open the central database and migrate it.
     *
     * <p>The caller owns the returned context: close it when the server stops, or pass it to {@link
     * ServerBootstrap#start(ServerContext)}, which takes ownership and closes it on failure.
     */
    public static ServerContext open(AppConfig config) throws IOException {
        var store = JdbiRunStore.pooled(config.database());
        try {
            store.migrate();
        } catch (IOException | RuntimeException exception) {
            try {
                store.close();
            } catch (IOException close) {
                exception.addSuppressed(close);
            }
            throw exception;
        }
        return new ServerContext(config, UUID.randomUUID().toString(), Instant.now(), store);
    }

    public AppConfig config() {
        return config;
    }

    public String bootId() {
        return bootId;
    }

    public Instant startedAt() {
        return startedAt;
    }

    public JdbiRunStore store() {
        return store;
    }

    public RunCoordinator runs() {
        return runs;
    }

    public OpencodeService opencode() {
        return opencode;
    }

    void signalShutdown() {
        shutdown.countDown();
    }

    void awaitShutdown() throws InterruptedException {
        shutdown.await();
    }

    @Override
    public void close() throws IOException {
        opencode.close();
        runs.close();
        store.close();
    }
}
