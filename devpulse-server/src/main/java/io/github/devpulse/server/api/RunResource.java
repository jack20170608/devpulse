package io.github.devpulse.server.api;

import io.github.devpulse.execution.RunHistory;
import io.github.devpulse.server.ServerContext;
import io.github.devpulse.server.http.ApiException;
import io.github.devpulse.storage.model.RunRecord;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

@Path("/api/runs")
@Produces(MediaType.APPLICATION_JSON)
public final class RunResource {
    private static final int LOG_LIMIT = 65536;
    private final ServerContext context;

    public RunResource(ServerContext context) {
        this.context = context;
    }

    public record Submit(String directory, String workflow, Integer jobs, String bash) {}

    public record Submitted(String runId) {}

    public record RunItem(RunRecord run, String workspace) {}

    public record RunList(List<RunItem> runs) {}

    public record Log(String text, boolean truncated) {}

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    public Response submit(Submit body) {
        if (body == null) {
            throw new ApiException(400, "USAGE", "A request body is required.");
        }
        var id = context.runs().submit(body.directory(), body.workflow(), body.jobs(), body.bash());
        return Response.status(202).entity(new Submitted(id)).build();
    }

    @GET
    public RunList list() {
        try {
            var result = new ArrayList<RunItem>();
            for (var run : context.store().runs(null, 100)) {
                var workspace =
                        context.store()
                                .workspace(run.workspaceId())
                                .orElseThrow(() -> new IOException("Missing run workspace."));
                var history =
                        new RunHistory(java.nio.file.Path.of(workspace.path()), context.store());
                history.get(run.id());
                var observed =
                        context.store()
                                .run(run.id())
                                .orElseThrow(() -> new IOException("Missing run."));
                result.add(new RunItem(observed, workspace.path()));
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

    private RunHistory history(String id) throws IOException {
        var run =
                context.store()
                        .run(id)
                        .orElseThrow(
                                () -> new ApiException(404, "TARGET_INVALID", "Run not found."));
        var workspace =
                context.store()
                        .workspace(run.workspaceId())
                        .orElseThrow(() -> new IOException("Missing run workspace."));
        return new RunHistory(java.nio.file.Path.of(workspace.path()), context.store());
    }
}
