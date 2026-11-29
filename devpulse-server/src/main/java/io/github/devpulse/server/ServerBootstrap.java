package io.github.devpulse.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.devpulse.bash.EnvironmentGatherer;
import io.github.devpulse.storage.JdbiRunStore;
import io.muserver.Method;
import io.muserver.MuRequest;
import io.muserver.MuResponse;
import io.muserver.MuServer;
import io.muserver.MuServerBuilder;
import io.muserver.RouteHandler;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Builds the loopback HTTP server: the read-only environment endpoints and the workflow registry,
 * with the Host and client-header checks on every request, plus a state file so a client can find
 * the port the OS assigned.
 *
 * <p>This class owns process lifecycle and route assembly. The workflow endpoints live in {@link
 * WorkflowApi}, and every JSON body goes through {@link ApiJson}, so no handler repeats the guard,
 * the error envelope, or the response write.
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
        var api = new WorkflowApi(store);
        var bootId = UUID.randomUUID().toString();
        var startedAt = Instant.now();
        MuServer server;
        try {
            server =
                    MuServerBuilder.httpServer()
                            .withInterface(settings.host())
                            .withHttpPort(settings.port())
                            .addHandler(
                                    Method.GET,
                                    "/api/health",
                                    route((request, response, params) ->
                                            ApiJson.write(
                                                    response,
                                                    200,
                                                    healthJson(
                                                            bootId,
                                                            startedAt,
                                                            settings.directory()))))
                            .addHandler(
                                    Method.GET,
                                    "/api/doctor",
                                    route((request, response, params) ->
                                            ApiJson.write(
                                                    response,
                                                    200,
                                                    doctorJson(settings.directory()))))
                            .addHandler(Method.GET, "/api/workflows", route(api::list))
                            .addHandler(Method.GET, "/api/workflows/{id}", route(api::get))
                            .addHandler(Method.PUT, "/api/workflows/{id}", route(api::push))
                            .addHandler(
                                    Method.GET,
                                    "/api/workflows/{id}/revisions",
                                    route(api::revisions))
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

    /**
     * Wrap a handler with the request guard and the uniform error rendering.
     *
     * <p>Every route runs through this adapter, so {@link ApiError} thrown anywhere in a handler
     * becomes the standard error envelope, and an unexpected {@link IOException} becomes a 500
     * instead of a transport-level failure.
     */
    private static RouteHandler route(Route handler) {
        return (request, response, params) -> {
            try {
                if (!guard(request, response)) {
                    return;
                }
                handler.handle(request, response, params);
            } catch (ApiError error) {
                ApiJson.error(response, error.status(), error.code(), error.getMessage());
            } catch (IOException exception) {
                ApiJson.error(response, 500, "INFRASTRUCTURE", exception.getMessage());
            }
        };
    }

    /** Run a handler only after the Host and client-header checks pass. */
    private static boolean guard(MuRequest request, MuResponse response) throws IOException {
        if (!Auth.hostAllowed(request.headers().get("Host"), request.serverURI().getPort())) {
            ApiJson.error(response, 400, "BAD_HOST", "The Host header does not name this server.");
            return false;
        }
        if (!Auth.clientHeader(request.headers().get(Auth.CLIENT_HEADER))) {
            ApiJson.error(
                    response,
                    403,
                    "CLIENT_HEADER_REQUIRED",
                    "Send " + Auth.CLIENT_HEADER + " to identify the client.");
            return false;
        }
        return true;
    }

    @FunctionalInterface
    private interface Route {
        void handle(MuRequest request, MuResponse response, Map<String, String> params)
                throws IOException;
    }

    // --- environment endpoints ------------------------------------------------

    private static JsonObject healthJson(
            String bootId, Instant startedAt, java.nio.file.Path directory) throws IOException {
        var root = new JsonObject();
        root.addProperty("view", "health");
        root.addProperty("version", VERSION);
        root.addProperty("bootId", bootId);
        root.addProperty("uptimeMs", Duration.between(startedAt, Instant.now()).toMillis());
        root.addProperty("pid", ProcessHandle.current().pid());
        root.addProperty("directory", directory.toString());
        return root;
    }

    /**
     * The environment report, using the same source as {@code devpulse doctor}.
     *
     * <p>A missing Bash is reported as a field rather than a failure: the endpoint answers, and the
     * client decides what to do about an environment that cannot run tasks.
     */
    private static JsonObject doctorJson(java.nio.file.Path directory) throws IOException {
        var root = new JsonObject();
        root.addProperty("view", "doctor");
        try {
            var facts = new EnvironmentGatherer().gather(directory, null);
            var environment = new JsonObject();
            environment.addProperty("os", facts.os());
            environment.addProperty("java", facts.javaVersion());
            environment.addProperty("bash", facts.bash().executable().toString());
            root.add("environment", environment);
            var tools = new JsonArray();
            for (var tool : facts.tools()) {
                var item = new JsonObject();
                item.addProperty("name", tool.name());
                item.addProperty("available", !tool.location().isEmpty());
                item.addProperty("location", tool.location());
                tools.add(item);
            }
            root.add("tools", tools);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            root.addProperty("error", "environment check interrupted");
        } catch (IOException exception) {
            root.addProperty("error", exception.getMessage());
        }
        return root;
    }

    private static String implementationVersion() {
        var version = ServerBootstrap.class.getPackage().getImplementationVersion();
        return version == null ? "development" : version;
    }
}
