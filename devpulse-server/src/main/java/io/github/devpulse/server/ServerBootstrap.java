package io.github.devpulse.server;

import io.github.devpulse.server.api.SystemResource;
import io.github.devpulse.server.api.WorkflowResource;
import io.github.devpulse.server.http.ApiException;
import io.github.devpulse.server.http.AuthHandler;
import io.github.devpulse.server.json.Json;
import io.github.devpulse.server.state.ServerState;
import io.muserver.MuServer;
import io.muserver.MuServerBuilder;
import io.muserver.rest.RestHandlerBuilder;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;

/**
 * Builds the loopback HTTP server around a {@link ServerContext}: MuServer's JAX-RS layer serves
 * the environment endpoints and the workflow registry, an {@link AuthHandler} guards every request
 * first, and a state file records the port the OS assigned.
 *
 * <p>{@link #start(ServerContext)} takes ownership of the context. On success the returned {@link
 * Running} closes it; on failure the context is closed before the exception escapes.
 */
public final class ServerBootstrap {
    public static final String VERSION = implementationVersion();
    private static final Logger LOGGER = LoggerFactory.getLogger(ServerBootstrap.class);

    private ServerBootstrap() {}

    /** A running server and the facts a caller needs to reach or stop it. */
    public static final class Running implements AutoCloseable {
        private final MuServer server;
        private final ServerContext context;
        private final Instant startedAt = Instant.now();

        private Running(MuServer server, ServerContext context) {
            this.server = server;
            this.context = context;
        }

        public int port() {
            return server.uri().getPort();
        }

        public String bootId() {
            return context.bootId();
        }

        public Duration uptime() {
            return Duration.between(startedAt, Instant.now());
        }

        @Override
        public void close() {
            LOGGER.info("Shutting down (boot {})", context.bootId());
            server.stop();
            try {
                context.close();
            } catch (IOException exception) {
                LOGGER.warn("Could not close the server context: {}", exception.getMessage());
            }
        }
    }

    public static Running start(ServerContext context) throws IOException {
        var settings = context.settings();
        var rest =
                RestHandlerBuilder.restHandler(
                                new SystemResource(context), new WorkflowResource(context))
                        .addCustomReader(Json.provider())
                        .addCustomWriter(Json.provider())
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
            try {
                context.close();
            } catch (IOException close) {
                exception.addSuppressed(close);
            }
            throw exception;
        }
        var handle = new Running(server, context);
        try {
            new ServerState(
                            ProcessHandle.current().pid(),
                            handle.port(),
                            context.bootId(),
                            VERSION,
                            context.startedAt())
                    .write(settings.stateFile());
        } catch (IOException exception) {
            server.stop();
            try {
                context.close();
            } catch (IOException close) {
                exception.addSuppressed(close);
            }
            throw exception;
        }
        LOGGER.info(
                "Listening on http://127.0.0.1:{} (boot {}, version {})",
                handle.port(),
                context.bootId(),
                VERSION);
        return handle;
    }

    private static String implementationVersion() {
        var version = ServerBootstrap.class.getPackage().getImplementationVersion();
        return version == null ? "development" : version;
    }
}
