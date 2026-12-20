package io.github.devpulse.server;

import static io.muserver.openapi.ComponentsObjectBuilder.componentsObject;
import static io.muserver.openapi.InfoObjectBuilder.infoObject;
import static io.muserver.openapi.OpenAPIObjectBuilder.openAPIObject;
import static io.muserver.openapi.SecurityRequirementObjectBuilder.securityRequirementObject;
import static io.muserver.openapi.SecuritySchemeObjectBuilder.securitySchemeObject;
import static io.muserver.openapi.ServerObjectBuilder.serverObject;

import io.github.devpulse.server.api.RunResource;
import io.github.devpulse.server.api.SessionResource;
import io.github.devpulse.server.api.SystemResource;
import io.github.devpulse.server.api.WorkflowResource;
import io.github.devpulse.server.config.WebConfig;
import io.github.devpulse.server.http.ApiException;
import io.github.devpulse.server.http.AuthHandler;
import io.github.devpulse.server.http.SessionTokens;
import io.github.devpulse.server.json.Json;
import io.github.devpulse.server.opencode.OpencodeResource;
import io.github.devpulse.server.state.ServerState;
import io.muserver.Method;
import io.muserver.MuServer;
import io.muserver.MuServerBuilder;
import io.muserver.handlers.ResourceHandlerBuilder;
import io.muserver.rest.RestHandlerBuilder;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;

/**
 * Builds the loopback HTTP server around a {@link ServerContext}: MuServer's JAX-RS layer serves
 * the environment endpoints and workflow files, an {@link AuthHandler} guards every request first,
 * and a state file records the port the OS assigned.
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
        private final String token;
        private final Instant startedAt = Instant.now();
        private final AtomicBoolean closed = new AtomicBoolean();

        private Running(MuServer server, ServerContext context, String token) {
            this.server = server;
            this.context = context;
            this.token = token;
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

        /** The per-boot browser token, or {@code null} when browser authentication is disabled. */
        String token() {
            return token;
        }

        String tokenUrl() {
            if (token == null) {
                throw new IllegalStateException("Browser authentication is disabled.");
            }
            return "http://127.0.0.1:" + port() + "/?token=" + token;
        }

        @Override
        public void close() {
            if (!closed.compareAndSet(false, true)) {
                return;
            }
            LOGGER.info("Shutting down (boot {})", context.bootId());
            server.stop();
            try {
                context.close();
            } catch (IOException exception) {
                LOGGER.warn("Could not close the server context: {}", exception.getMessage());
            }
            try {
                ServerState.clear(context.config().stateFile(), context.bootId());
            } catch (IOException exception) {
                LOGGER.warn("Could not clear the server state: {}", exception.getMessage());
            }
        }
    }

    public static Running start(ServerContext context) throws IOException {
        return start(context, !context.config().web().browserAuth());
    }

    public static Running start(ServerContext context, boolean noBrowserAuth) throws IOException {
        var settings = context.config();
        var token = noBrowserAuth ? null : SessionTokens.newToken();
        var resources =
                token == null
                        ? new Object[] {
                            new SystemResource(context, noBrowserAuth),
                            new RunResource(context),
                            new WorkflowResource(),
                            new OpencodeResource(context.opencode())
                        }
                        : new Object[] {
                            new SystemResource(context, noBrowserAuth),
                            new SessionResource(token),
                            new RunResource(context),
                            new WorkflowResource(),
                            new OpencodeResource(context.opencode())
                        };
        var rest =
                RestHandlerBuilder.restHandler(resources)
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
                                                .response())
                        .withOpenApiJsonUrl("/openapi.json")
                        .withOpenApiHtmlUrl("/openapi.html")
                        .withOpenApiDocument(
                                openAPIObject()
                                        .withInfo(
                                                infoObject()
                                                        .withTitle("devpulse server API")
                                                        .withDescription(
                                                                "Loopback API for health, environment"
                                                                        + " checks and workflow files.")
                                                        .withVersion(VERSION)
                                                        .build())
                                        .withServers(
                                                List.of(
                                                        serverObject()
                                                                .withUrl(
                                                                        "http://127.0.0.1:"
                                                                                + WebConfig
                                                                                        .DEFAULT_PORT)
                                                                .withDescription(
                                                                        "Default loopback endpoint;"
                                                                                + " the actual port is in"
                                                                                + " the server state file.")
                                                                .build()))
                                        .withComponents(
                                                componentsObject()
                                                        .withSecuritySchemes(
                                                                Map.of(
                                                                        "sessionCookie",
                                                                        securitySchemeObject()
                                                                                .withType("apiKey")
                                                                                .withIn("cookie")
                                                                                .withName(
                                                                                        "devpulse_session")
                                                                                .withDescription(
                                                                                        "Browser"
                                                                                                + " session"
                                                                                                + " cookie set"
                                                                                                + " by the"
                                                                                                + " boot-token"
                                                                                                + " URL;"
                                                                                                + " the token"
                                                                                                + " URL is the"
                                                                                                + " first visit.")
                                                                                .build(),
                                                                        "clientHeader",
                                                                        securitySchemeObject()
                                                                                .withType("apiKey")
                                                                                .withIn("header")
                                                                                .withName(
                                                                                        "X-Devpulse-Client")
                                                                                .withDescription(
                                                                                        "CLI/script"
                                                                                                + " client"
                                                                                                + " header;"
                                                                                                + " any"
                                                                                                + " non-blank"
                                                                                                + " value.")
                                                                                .build()))
                                                        .build())
                                        .withSecurity(
                                                noBrowserAuth
                                                        ? List.of()
                                                        : List.of(
                                                                securityRequirementObject()
                                                                        .withRequirements(
                                                                                Map.of(
                                                                                        "sessionCookie",
                                                                                        List.of()))
                                                                        .build(),
                                                                securityRequirementObject()
                                                                        .withRequirements(
                                                                                Map.of(
                                                                                        "clientHeader",
                                                                                        List.of()))
                                                                        .build())));
        MuServer server;
        try {
            server =
                    MuServerBuilder.httpServer()
                            .withInterface(settings.host())
                            .withHttpPort(settings.port())
                            .addShutdownHook(false)
                            .addResponseCompleteListener(info -> {
                                if (info.request().method() == Method.POST
                                        && info.response().status() == 202
                                        && context.bootId()
                                                .equals(
                                                        info.response()
                                                                .headers()
                                                                .get(SystemResource.BOOT_HEADER))) {
                                    context.signalShutdown();
                                }
                            })
                            .addHandler(new AuthHandler(token, noBrowserAuth))
                            .addHandler(
                                    ResourceHandlerBuilder.classpathHandler("/static")
                                            .withDefaultFile("workbench.html")
                                            .build())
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
        var handle = new Running(server, context, token);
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
        if (noBrowserAuth) {
            LOGGER.warn(
                    "Browser authentication is disabled; local processes can access the server API"
                            + " (boot {}).",
                    context.bootId());
        } else {
            LOGGER.info(
                    "Open {} to authenticate this browser (boot {}).",
                    handle.tokenUrl(),
                    context.bootId());
        }
        return handle;
    }

    private static String implementationVersion() {
        var version = ServerBootstrap.class.getPackage().getImplementationVersion();
        return version == null ? "development" : version;
    }
}
