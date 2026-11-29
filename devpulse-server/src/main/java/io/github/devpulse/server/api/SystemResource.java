package io.github.devpulse.server.api;

import io.github.devpulse.bash.EnvironmentGatherer;
import io.github.devpulse.server.ServerBootstrap;
import io.github.devpulse.server.ServerContext;
import io.muserver.rest.Description;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/** The read-only environment endpoints, matching what {@code devpulse doctor} reports. */
@Description("Health and environment endpoints.")
@Path("/api")
@Produces(MediaType.APPLICATION_JSON)
public final class SystemResource {
    private final ServerContext context;

    public SystemResource(ServerContext context) {
        this.context = context;
    }

    @GET
    @Path("/health")
    @Description("Liveness, build version, boot id, uptime and workspace directory.")
    public Health health() {
        return new Health(
                "health",
                ServerBootstrap.VERSION,
                context.bootId(),
                Duration.between(context.startedAt(), Instant.now()).toMillis(),
                ProcessHandle.current().pid(),
                context.settings().directory().toString());
    }

    /**
     * A missing Bash is a field, not a failed request: the endpoint answers, and the client decides
     * what to do about an environment that cannot run tasks.
     */
    @GET
    @Path("/doctor")
    @Description("Bash discovery and external-tool availability for this machine.")
    public Doctor doctor() {
        try {
            var facts = new EnvironmentGatherer().gather(context.settings().directory(), null);
            var environment =
                    new Environment(
                            facts.os(), facts.javaVersion(), facts.bash().executable().toString());
            var tools =
                    facts.tools().stream()
                            .map(tool ->
                                    new Tool(
                                            tool.name(),
                                            !tool.location().isEmpty(),
                                            tool.location()))
                            .toList();
            return new Doctor("doctor", environment, tools, null);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return new Doctor("doctor", null, null, "environment check interrupted");
        } catch (IOException exception) {
            return new Doctor("doctor", null, null, exception.getMessage());
        }
    }

    public record Health(
            String view,
            String version,
            String bootId,
            long uptimeMs,
            long pid,
            String directory) {}

    public record Doctor(String view, Environment environment, List<Tool> tools, String error) {}

    public record Environment(String os, String java, String bash) {}

    public record Tool(String name, boolean available, String location) {}
}
