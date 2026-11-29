package io.github.devpulse.server;

import io.github.devpulse.storage.JdbiRunStore;
import io.muserver.MuServer;
import io.muserver.MuServerBuilder;
import io.muserver.rest.RestHandlerBuilder;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;

/**
 * Builds the loopback HTTP server: MuServer's JAX-RS layer serves the environment endpoints and the
 * workflow registry, an {@link AuthHandler} guards every request first, and a state file records
 * the port the OS assigned.
 */
public final class ServerBootstrap {
    public static final String VERSION = implementationVersion();
    private static final Logger LOGGER = LoggerFactory.getLogger(ServerBootstrap.class);

    private ServerBootstrap() {}

    /** A running server and the facts a caller needs to reach or stop it. */
    public static final class Running implements AutoCloseable {
        private final MuServer server;
        private final JdbiRunStore store;
        private final String bootId;
        private final Instant startedAt = Instant.now();

        private Running(MuServer server, JdbiRunStore store, String bootId) {
            this.server = server;
            this.store = store;
            this.bootId = bootId;
        }

        public int port() {
            return server.uri().getPort();
        }

        public String bootId() {
            return bootId;
        }

        public Duration uptime() {
            return Duration.between(startedAt, Instant.now());
        }

        @Override
        public void close() {
            LOGGER.info("Shutting down (boot {})", bootId);
            server.stop();
            try {
                store.close();
            } catch (IOException exception) {
                LOGGER.warn("Could not close the workflow store: {}", exception.getMessage());
            }
        }
    }

    public static Running start(ServerSettings settings) throws IOException {
        var store = JdbiRunStore.pooled(settings.database());
        try {
            store.migrate();
        } catch (IOException | RuntimeException exception) {
            store.close();
            throw exception;
        }
        var bootId = UUID.randomUUID().toString();
        var startedAt = Instant.now();
        var rest =
                RestHandlerBuilder.restHandler(
                                new SystemResource(bootId, startedAt, settings.directory()),
                                new WorkflowResource(store))
                        .addCustomReader(Json.PROVIDER)
                        .addCustomWriter(Json.PROVIDER)
                        .addExceptionMapper(ApiException.class, ApiException::response)
                        .addExceptionMapper(
                                JacksonException.class,
                                exception ->
                                        new ApiException(
                                                        400,
                                                        "USAGE",
                                                        "The request body must be one JSON object.")
                                                .response());
        MuServer server;
        try {
            server =
                    MuServerBuilder.httpServer()
                            .withInterface(settings.host())
                            .withHttpPort(settings.port())
                            .addHandler(new AuthHandler())
                            .addHandler(rest)
                            .start();
        } catch (RuntimeException exception) {
            store.close();
            throw exception;
        }
        var handle = new Running(server, store, bootId);
        new ServerState(ProcessHandle.current().pid(), handle.port(), bootId, VERSION, startedAt)
                .write(settings.stateFile());
        LOGGER.info(
                "Listening on http://127.0.0.1:{} (boot {}, version {})",
                handle.port(),
                bootId,
                VERSION);
        return handle;
    }

    private static String implementationVersion() {
        var version = ServerBootstrap.class.getPackage().getImplementationVersion();
        return version == null ? "development" : version;
    }
}
