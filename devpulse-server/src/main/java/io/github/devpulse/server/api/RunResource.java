package io.github.devpulse.server.api;

import io.github.devpulse.bash.DaemonManager;
import io.github.devpulse.execution.PlanManifest;
import io.github.devpulse.execution.RunHistory;
import io.github.devpulse.execution.WorkflowRun;
import io.github.devpulse.server.ServerContext;
import io.github.devpulse.server.http.ApiException;
import io.github.devpulse.server.json.Json;
import io.github.devpulse.storage.model.RunRecord;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.StreamingOutput;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;

@Path("/api/runs")
@Produces(MediaType.APPLICATION_JSON)
public final class RunResource {
    private static final Logger LOGGER = LoggerFactory.getLogger(RunResource.class);
    private static final int LOG_LIMIT = 65536;
    private final ServerContext context;

    public RunResource(ServerContext context) {
        this.context = context;
    }

    public record WorkflowSelection(String source, String name) {}

    public record ExecutionContext(String directory) {}

    public record Submit(
            ExecutionContext execution,
            WorkflowSelection workflow,
            Integer jobs,
            String bash,
            List<String> tags,
            List<String> skipTags) {
        public Submit {
            tags = tags == null ? List.of() : List.copyOf(tags);
            skipTags = skipTags == null ? List.of() : List.copyOf(skipTags);
        }

        public Submit(
                ExecutionContext execution, WorkflowSelection workflow, Integer jobs, String bash) {
            this(execution, workflow, jobs, bash, List.of(), List.of());
        }

        public Submit(
                String directory,
                String workflow,
                Integer jobs,
                String bash,
                List<String> tags,
                List<String> skipTags) {
            this(
                    new ExecutionContext(directory),
                    new WorkflowSelection("path", workflow),
                    jobs,
                    bash,
                    tags,
                    skipTags);
        }

        public Submit(String directory, String workflow, Integer jobs, String bash) {
            this(directory, workflow, jobs, bash, List.of(), List.of());
        }
    }

    public record Submitted(String runId) {}

    public record Retry(boolean dryRun, boolean fromScratch, Integer jobs) {}

    public record Reserved(String submissionId) {}

    public record SubmissionStatus(
            String state, String runId, String errorCode, String errorMessage) {}

    public record RunItem(RunRecord run, String workspace) {}

    public record RunList(List<RunItem> runs) {}

    public record Log(String text, boolean truncated) {}

    public record History(List<RunHistory.Observation> runs) {}

    public record Daemons(Map<String, List<DaemonManager.Instance>> tasks) {}

    public record StopDaemons(String task, String instance) {}

    public record StopFailure(String task, String message) {}

    public record StopResult(List<String> stopped, List<StopFailure> failures) {}

    public record Completion(WorkflowRun.Result result, String errorCode, String errorMessage) {}

    public record ConsoleChunk(String text, long nextOffset) {}

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    public Response submit(Submit body) {
        if (body == null) {
            throw new ApiException(400, "USAGE", "A request body is required.");
        }

        var id = context.runs().submit(body);
        return Response.status(202).entity(new Submitted(id)).build();
    }

    @POST
    @Path("/submissions")
    @Consumes(MediaType.APPLICATION_JSON)
    public Response reserve(Submit body) {
        if (body == null) {
            throw new ApiException(400, "USAGE", "A request body is required.");
        }
        return Response.status(201).entity(new Reserved(context.runs().reserve(body))).build();
    }

    @POST
    @Path("/submissions/{id}/start")
    public Response start(@PathParam("id") String id) {
        context.runs().start(id);
        return Response.accepted().build();
    }

    @GET
    @Path("/submissions/{id}")
    public SubmissionStatus submission(@PathParam("id") String id) {
        return context.runs().submissionStatus(id);
    }

    @POST
    @Path("/submissions/{id}/cancel")
    public Response cancelSubmission(@PathParam("id") String id) {
        context.runs().cancelSubmission(id);
        return Response.accepted().build();
    }

    @POST
    @Path("/{id}/cancel")
    public Response cancel(@PathParam("id") String id) {
        context.runs().cancel(id);
        return Response.accepted().build();
    }

    @POST
    @Path("/{id}/retry")
    @Consumes(MediaType.APPLICATION_JSON)
    public Response retry(@PathParam("id") String id, Retry body) {
        if (body == null) {
            throw new ApiException(400, "USAGE", "A request body is required.");
        }
        try {
            var result = context.runs().retry(history(id), id, body);
            return body.dryRun()
                    ? Response.ok(result.plan()).build()
                    : Response.accepted(new Submitted(result.runId())).build();
        } catch (IOException exception) {
            throw new ApiException(409, "RETRY_REFUSED", exception.getMessage());
        }
    }

    @GET
    public RunList list() {
        try {
            var result = new ArrayList<RunItem>();
            for (var run : context.store().runs(null, 100)) {
                // One stale run (moved/deleted workspace) must not hide the whole dashboard.
                try {
                    var workspace = context.store().workspace(run.workspaceId()).orElse(null);
                    if (workspace == null) {
                        LOGGER.debug("Skipping run {}: missing workspace", run.id());
                        continue;
                    }
                    var history =
                            new RunHistory(
                                    java.nio.file.Path.of(workspace.path()),
                                    context.config().runs(),
                                    context.store());
                    // Recover a stale RUNNING record before reading it back from the store.
                    history.get(run.id());
                    var observed = context.store().run(run.id()).orElse(null);
                    if (observed == null) {
                        LOGGER.debug("Skipping run {}: disappeared while listing", run.id());
                        continue;
                    }
                    result.add(new RunItem(observed, workspace.path()));
                } catch (IOException | RuntimeException exception) {
                    LOGGER.debug("Skipping run {}: {}", run.id(), exception.getMessage());
                }
            }
            return new RunList(result);
        } catch (IOException exception) {
            throw new ApiException(500, "INFRASTRUCTURE", exception.getMessage());
        }
    }

    @GET
    @Path("/{id}")
    public RunHistory.Observation get(@PathParam("id") String id) {
        try {
            return history(id).get(id);
        } catch (IOException exception) {
            throw new ApiException(500, "INFRASTRUCTURE", exception.getMessage());
        }
    }

    @GET
    @Path("/history")
    public History workspaceHistory(
            @QueryParam("directory") String directory, @QueryParam("latest") boolean latest) {
        if (directory == null || directory.isBlank()) {
            throw new ApiException(400, "USAGE", "A workspace directory is required.");
        }
        try {
            var workspace = java.nio.file.Path.of(directory).toRealPath();
            var history = new RunHistory(workspace, context.config().runs(), context.store());
            return new History(latest ? history.latest().stream().toList() : history.list());
        } catch (IllegalArgumentException exception) {
            throw new ApiException(400, "USAGE", exception.getMessage());
        } catch (IOException exception) {
            throw new ApiException(500, "INFRASTRUCTURE", exception.getMessage());
        }
    }

    @GET
    @Path("/{id}/plan")
    public PlanManifest plan(@PathParam("id") String id) {
        try {
            var history = history(id);
            history.get(id);
            return history.plan(id);
        } catch (IOException exception) {
            throw new ApiException(409, "RETRY_REFUSED", exception.getMessage());
        }
    }

    @GET
    @Path("/{id}/completion")
    public Response completion(@PathParam("id") String id) {
        try {
            var history = history(id);
            var snapshot = history.get(id).snapshot();
            if (context.runs().isActive(id)) {
                return Response.accepted().build();
            }
            var file = history.runDirectory(snapshot).resolve("completion.json");
            if (Files.isRegularFile(file)) {
                return Response.ok(Json.fromJson(Files.readString(file), Completion.class)).build();
            }
            throw new ApiException(500, "INFRASTRUCTURE", "Run completion is unavailable.");
        } catch (IOException | JacksonException exception) {
            throw new ApiException(500, "INFRASTRUCTURE", exception.getMessage());
        }
    }

    @GET
    @Path("/{id}/console")
    public ConsoleChunk console(
            @PathParam("id") String id, @QueryParam("offset") @DefaultValue("0") long offset) {
        if (offset < 0) {
            throw new ApiException(400, "USAGE", "Console offset must not be negative.");
        }
        try {
            var history = history(id);
            var snapshot = history.get(id).snapshot();
            var file = history.runDirectory(snapshot).resolve("console.log");
            if (!Files.isRegularFile(file)) {
                return new ConsoleChunk("", offset);
            }
            try (var channel = FileChannel.open(file, StandardOpenOption.READ)) {
                var size = channel.size();
                if (offset > size) {
                    throw new ApiException(400, "USAGE", "Console offset exceeds file size.");
                }
                var bytes = ByteBuffer.allocate((int) Math.min(size - offset, LOG_LIMIT));
                channel.position(offset);
                while (bytes.hasRemaining() && channel.read(bytes) != -1) {}
                bytes.flip();
                var chars = CharBuffer.allocate(bytes.remaining());
                var decoder =
                        StandardCharsets.UTF_8
                                .newDecoder()
                                .onMalformedInput(CodingErrorAction.REPLACE)
                                .onUnmappableCharacter(CodingErrorAction.REPLACE);
                var result = decoder.decode(bytes, chars, false);
                if (result.isError()) {
                    result.throwException();
                }
                chars.flip();
                return new ConsoleChunk(chars.toString(), offset + bytes.position());
            }
        } catch (IOException exception) {
            throw new ApiException(500, "INFRASTRUCTURE", exception.getMessage());
        }
    }

    @GET
    @Path("/{id}/logs/{task}")
    public Log log(@PathParam("id") String id, @PathParam("task") String name) {
        try {
            var history = history(id);
            var snapshot = history.get(id).snapshot();
            var task =
                    snapshot.tasks().stream()
                            .filter(item -> item.name().equals(name))
                            .findFirst()
                            .orElseThrow(() ->
                                    new ApiException(404, "TARGET_INVALID", "Task not found."));
            var file = history.logFile(snapshot, task);
            if (!Files.exists(file)) {
                return new Log("", false);
            }
            try (var channel = FileChannel.open(file, StandardOpenOption.READ)) {
                var size = channel.size();
                var length = (int) Math.min(size, LOG_LIMIT);
                var buffer = ByteBuffer.allocate(length);
                channel.position(size - length);
                while (buffer.hasRemaining() && channel.read(buffer) != -1) {}
                buffer.flip();
                return new Log(StandardCharsets.UTF_8.decode(buffer).toString(), size > length);
            }
        } catch (IOException exception) {
            throw new ApiException(500, "INFRASTRUCTURE", exception.getMessage());
        }
    }

    @GET
    @Path("/{id}/logs/{task}/stream")
    @Produces(MediaType.TEXT_PLAIN)
    public Response logStream(@PathParam("id") String id, @PathParam("task") String name) {
        try {
            var history = history(id);
            var snapshot = history.get(id).snapshot();
            var task =
                    snapshot.tasks().stream()
                            .filter(item -> item.name().equals(name))
                            .findFirst()
                            .orElseThrow(() ->
                                    new ApiException(404, "TARGET_INVALID", "Task not found."));
            var file = history.logFile(snapshot, task);
            if (!Files.isRegularFile(file)) {
                return Response.noContent().build();
            }
            StreamingOutput stream =
                    output -> {
                        try (var input = Files.newInputStream(file)) {
                            input.transferTo(output);
                        }
                    };
            return Response.ok(stream, MediaType.TEXT_PLAIN).build();
        } catch (IOException exception) {
            throw new ApiException(500, "INFRASTRUCTURE", exception.getMessage());
        }
    }

    @GET
    @Path("/{id}/daemons")
    public Daemons daemons(@PathParam("id") String id) {
        try {
            var history = history(id);
            var snapshot = history.get(id).snapshot();
            return new Daemons(
                    DaemonManager.instances(
                            context.store(),
                            history.runDirectory(snapshot),
                            snapshot.tasks().stream().map(RunHistory.TaskState::id).toList()));
        } catch (IOException exception) {
            throw new ApiException(500, "INFRASTRUCTURE", exception.getMessage());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new ApiException(503, "INTERRUPTED", "Daemon inspection interrupted.");
        }
    }

    @POST
    @Path("/{id}/daemons/stop")
    @Consumes(MediaType.APPLICATION_JSON)
    public StopResult stopDaemons(@PathParam("id") String id, StopDaemons body) {
        if (body == null || (body.instance() != null && body.task() == null)) {
            throw new ApiException(400, "USAGE", "An instance requires a task name.");
        }
        try {
            var history = history(id);
            var snapshot = history.get(id).snapshot();
            var directory = history.runDirectory(snapshot);
            var selected = new ArrayList<RunHistory.TaskState>();
            for (var task : snapshot.tasks().reversed()) {
                if ((body.task() == null || body.task().equals(task.name()))
                        && DaemonManager.recorded(context.store(), directory, task.id())) {
                    selected.add(task);
                }
            }
            if (selected.isEmpty() && body.task() != null) {
                throw new ApiException(
                        404,
                        "TARGET_INVALID",
                        "No daemon process recorded for task: " + body.task());
            }
            var stopped = new ArrayList<String>();
            var failures = new ArrayList<StopFailure>();
            for (var task : selected) {
                try {
                    if (body.instance() == null) {
                        DaemonManager.stop(context.store(), directory, task.id());
                    } else {
                        DaemonManager.stop(context.store(), directory, task.id(), body.instance());
                    }
                    stopped.add(task.name());
                } catch (IOException exception) {
                    var message = new StringBuilder(exception.getMessage());
                    for (var suppressed : exception.getSuppressed()) {
                        message.append("\n").append(suppressed.getMessage());
                    }
                    failures.add(new StopFailure(task.name(), message.toString()));
                }
            }
            return new StopResult(List.copyOf(stopped), List.copyOf(failures));
        } catch (IOException exception) {
            throw new ApiException(500, "INFRASTRUCTURE", exception.getMessage());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new ApiException(503, "INTERRUPTED", "Daemon stop interrupted.");
        }
    }

    private RunHistory history(String id) throws IOException {
        var run =
                context.store()
                        .run(id)
                        .orElseThrow(() ->
                                new ApiException(404, "TARGET_INVALID", "Run not found: " + id));
        var workspace =
                context.store()
                        .workspace(run.workspaceId())
                        .orElseThrow(() -> new IOException("Missing run workspace."));
        return new RunHistory(
                java.nio.file.Path.of(workspace.path()), context.config().runs(), context.store());
    }
}
