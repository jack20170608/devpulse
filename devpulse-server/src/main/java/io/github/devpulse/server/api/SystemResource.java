package io.github.devpulse.server.api;

import io.github.devpulse.bash.BashShell;
import io.github.devpulse.bash.EnvironmentGatherer;
import io.github.devpulse.server.ServerBootstrap;
import io.github.devpulse.server.ServerContext;
import io.github.devpulse.server.config.ServerSettings;
import io.github.devpulse.server.http.ApiException;
import io.muserver.rest.Description;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import java.io.IOException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.Files;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/** Health, diagnostics and administration for the local server. */
@Description("Health, diagnostics and administration for the local server.")
@Path("/api")
@Produces(MediaType.APPLICATION_JSON)
public final class SystemResource {
    public static final String STOP_PATH = "/api/server/stop";
    public static final String BOOT_HEADER = "X-Devpulse-Boot-Id";
    private static final int DIRECTORY_LIMIT = 300;
    private final ServerContext context;
    private final boolean noBrowserAuth;

    public SystemResource(ServerContext context, boolean noBrowserAuth) {
        this.context = context;
        this.noBrowserAuth = noBrowserAuth;
    }

    @GET
    @Path("/workspaces/directories")
    @Description("List immediate subdirectories of an absolute server path, or of the user home.")
    public Directories directories(
            @QueryParam("path") String path,
            @QueryParam("hidden") @DefaultValue("false") boolean hidden) {
        try {
            var requested =
                    java.nio.file.Path.of(path == null ? System.getProperty("user.home") : path);
            if (!requested.isAbsolute()) {
                throw new ApiException(400, "USAGE", "Enter an absolute directory path.");
            }
            var root = requested.toRealPath();
            if (!Files.isDirectory(root)) {
                throw new ApiException(404, "TARGET_INVALID", "The path is not a directory.");
            }
            var names = new TreeSet<String>();
            var truncated = false;
            try (var entries = Files.newDirectoryStream(root)) {
                for (var entry : entries) {
                    var name = entry.getFileName().toString();
                    if (Files.isDirectory(entry)
                            && (hidden || (!name.startsWith(".") && !Files.isHidden(entry)))) {
                        names.add(name);
                        if (names.size() > DIRECTORY_LIMIT) {
                            names.pollLast();
                            truncated = true;
                        }
                    }
                }
            }
            var parent = root.getParent();
            return new Directories(
                    root.toString(),
                    parent == null ? null : parent.toString(),
                    names.stream()
                            .map(name -> new DirectoryEntry(name, root.resolve(name).toString()))
                            .toList(),
                    truncated);
        } catch (IllegalArgumentException exception) {
            throw new ApiException(400, "USAGE", "Invalid directory path.");
        } catch (IOException | DirectoryIteratorException | SecurityException exception) {
            throw new ApiException(404, "TARGET_INVALID", "Could not read the directory.");
        }
    }

    public record Directories(
            String path, String parent, List<DirectoryEntry> directories, boolean truncated) {}

    public record DirectoryEntry(String name, String path) {}

    @GET
    @Path("/server/config")
    @Description("The running server's startup settings, excluding secrets.")
    public Configuration config(@Context UriInfo uri) {
        var settings = context.settings();
        var config = settings.config();
        var values = new LinkedHashMap<String, String>();
        if (config != null) {
            values.putAll(config.values());
        }
        values.put("server.host", settings.host());
        values.put("server.port", Integer.toString(uri.getBaseUri().getPort()));
        values.put("run.directory", settings.directory().toAbsolutePath().normalize().toString());
        values.put("run.bash", settings.bash() == null ? "auto" : settings.bash().toString());
        values.put("run.max-jobs", Integer.toString(settings.maxJobs()));
        values.put("storage.database", settings.database().toString());
        values.put("storage.runs", settings.runs().toString());
        values.put("server.no-browser-auth", Boolean.toString(noBrowserAuth));
        return new Configuration(
                context.bootId(),
                config == null ? null : config.file().toString(),
                values,
                config == null ? Map.of() : config.sources());
    }

    @POST
    @Path("/server/stop")
    @Description("Stop this boot of the server only after the run/daemon safety checks pass.")
    public Response stop(@HeaderParam(BOOT_HEADER) String bootId) {
        if (!context.bootId().equals(bootId)) {
            throw new ApiException(409, "SERVER_IDENTITY", "The server boot ID does not match.");
        }
        context.runs().requestStop();
        return Response.accepted().header(BOOT_HEADER, context.bootId()).build();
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
    @Description("Bash, external tools and storage accessibility for this server.")
    public Doctor doctor() {
        var report = inspect(context.settings());
        var checks = new ArrayList<>(report.checks());
        try {
            checks.add(
                    new Check(
                            "storage.schema", true, "version " + context.store().schemaVersion()));
        } catch (IOException exception) {
            checks.add(new Check("storage.schema", false, exception.getMessage()));
        }
        return new Doctor(
                report.view(),
                report.environment(),
                report.tools(),
                report.error(),
                checks,
                context.bootId());
    }

    public static Doctor inspect(ServerSettings settings) {
        var database =
                settings.database().resolveSibling(settings.database().getFileName() + ".mv.db");
        var checks =
                List.of(
                        fileCheck("storage.database", database),
                        directoryCheck("storage.runs", settings.runs(), true, false),
                        fileCheck("server.state", settings.stateFile()),
                        directoryCheck("run.directory", settings.directory(), false, true));
        Environment environment = null;
        try {
            var bash = BashShell.discover(settings.bash());
            environment =
                    new Environment(
                            System.getProperty("os.name"),
                            System.getProperty("java.version"),
                            bash.executable().toString());
            var facts = new EnvironmentGatherer().inventory(settings.directory(), bash);
            var tools =
                    facts.tools().stream()
                            .map(tool ->
                                    new Tool(
                                            tool.name(),
                                            !tool.location().isEmpty(),
                                            tool.location()))
                            .toList();
            return new Doctor("doctor", environment, tools, null, checks, null);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return new Doctor(
                    "doctor", environment, null, "environment check interrupted", checks, null);
        } catch (IOException exception) {
            return new Doctor("doctor", environment, null, exception.getMessage(), checks, null);
        }
    }

    private static Check fileCheck(String name, java.nio.file.Path file) {
        var path = file.toAbsolutePath().normalize();
        if (!Files.notExists(path)
                && !(Files.isRegularFile(path)
                        && Files.isReadable(path)
                        && Files.isWritable(path))) {
            return new Check(name, false, "Not a readable and writable file: " + path);
        }
        var parent = directoryCheck(name, path.getParent(), true, false);
        return parent.ok() ? new Check(name, true, path.toString()) : parent;
    }

    private static Check directoryCheck(
            String name, java.nio.file.Path directory, boolean writable, boolean mustExist) {
        var path = directory.toAbsolutePath().normalize();
        var existing = path;
        while (!mustExist && Files.notExists(existing) && existing.getParent() != null) {
            existing = existing.getParent();
        }
        var ok =
                Files.isDirectory(existing)
                        && Files.isReadable(existing)
                        && (!writable || Files.isWritable(existing))
                        && (!existing.getFileSystem()
                                        .supportedFileAttributeViews()
                                        .contains("posix")
                                || Files.isExecutable(existing));
        return new Check(
                name,
                ok,
                ok
                        ? path.toString()
                        : "Directory is missing or not accessible with required permissions: "
                                + existing);
    }

    public record Health(
            String view,
            String version,
            String bootId,
            long uptimeMs,
            long pid,
            String directory) {}

    public record Configuration(
            String bootId, String file, Map<String, String> values, Map<String, String> sources) {}

    public record Doctor(
            String view,
            Environment environment,
            List<Tool> tools,
            String error,
            List<Check> checks,
            String bootId) {}

    public record Check(String name, boolean ok, String detail) {}

    public record Environment(String os, String java, String bash) {}

    public record Tool(String name, boolean available, String location) {}
}
