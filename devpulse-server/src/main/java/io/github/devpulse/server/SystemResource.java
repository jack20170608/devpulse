package io.github.devpulse.server;

import io.github.devpulse.bash.EnvironmentGatherer;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/** The read-only environment endpoints, matching what {@code devpulse doctor} reports. */
@Path("/api")
@Produces(MediaType.APPLICATION_JSON)
public final class SystemResource {
    private final String bootId;
    private final Instant startedAt;
    private final java.nio.file.Path directory;

    public SystemResource(String bootId, Instant startedAt, java.nio.file.Path directory) {
        this.bootId = bootId;
        this.startedAt = startedAt;
        this.directory = directory;
    }

    @GET
    @Path("/health")
    public Health health() {
        return new Health(
                "health",
                ServerBootstrap.VERSION,
                bootId,
                Duration.between(startedAt, Instant.now()).toMillis(),
                ProcessHandle.current().pid(),
                directory.toString());
    }

    /**
     * A missing Bash is a field, not a failed request: the endpoint answers, and the client decides
     * what to do about an environment that cannot run tasks.
     */
    @GET
    @Path("/doctor")
    public Doctor doctor() {
        try {
            var facts = new EnvironmentGatherer().gather(directory, null);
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
