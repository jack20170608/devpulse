package io.github.devpulse.server;

import io.github.devpulse.storage.JdbiRunStore;
import io.github.devpulse.storage.WorkflowConflictException;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import java.io.IOException;
import java.util.List;

/**
 * The workflow registry endpoints: list, read a head or a revision, push a revision, list history.
 *
 * <p>Paths, verbs and media types are declared on the methods; request bodies are records that the
 * Jackson provider deserializes, and responses are records it serializes. A failure with a defined
 * HTTP answer is an {@link ApiException}, which the bootstrap maps to the error envelope.
 */
@Path("/api/workflows")
@Produces(MediaType.APPLICATION_JSON)
public final class WorkflowResource {
    private static final int DEFAULT_REVISIONS = 20;
    private static final int MAX_REVISIONS = 100;

    private final JdbiRunStore store;

    public WorkflowResource(JdbiRunStore store) {
        this.store = store;
    }

    @GET
    public WorkflowDto.ListEnvelope list(@QueryParam("project") String project) {
        var resolved = Projects.resolve(project);
        List<WorkflowDto.Summary> workflows =
                io(() -> store.listWorkflows(resolved.id())).stream()
                        .map(WorkflowDto::summary)
                        .toList();
        return new WorkflowDto.ListEnvelope("workflows", WorkflowDto.project(resolved), workflows);
    }

    @GET
    @Path("/{id}")
    public WorkflowDto.Envelope get(
            @PathParam("id") String id,
            @QueryParam("project") String project,
            @QueryParam("revision") String revision) {
        var resolved = Projects.resolve(project);
        if (revision != null && !revision.isBlank()) {
            var number = revisionNumber(revision);
            var found =
                    io(() -> store.findRevision(resolved.id(), id, number))
                            .orElseThrow(() ->
                                    new ApiException(
                                            404,
                                            "TARGET_INVALID",
                                            "No revision " + revision + " of " + id));
            return envelope(resolved, WorkflowDto.detail(found));
        }
        var head =
                io(() -> store.findWorkflow(resolved.id(), id))
                        .orElseThrow(() ->
                                new ApiException(
                                        404, "TARGET_INVALID", "Workflow not found: " + id));
        return envelope(resolved, WorkflowDto.detail(head));
    }

    @PUT
    @Path("/{id}")
    @Consumes(MediaType.APPLICATION_JSON)
    public WorkflowDto.Envelope push(
            @PathParam("id") String id,
            WorkflowDto.PushRequest body,
            @QueryParam("project") String project) {
        var path = body != null && body.project() != null ? body.project() : project;
        var resolved = Projects.resolve(path);
        try {
            var head =
                    io(() ->
                            store.push(
                                    resolved,
                                    id,
                                    body == null ? null : body.name(),
                                    body == null ? null : body.content(),
                                    body == null ? null : body.baseRevision()));
            return envelope(resolved, WorkflowDto.detail(head));
        } catch (WorkflowConflictException exception) {
            var current = exception.current();
            throw new ApiException(
                    409,
                    "WORKFLOW_CONFLICT",
                    exception.getMessage(),
                    current.revision(),
                    current.contentHash());
        } catch (IllegalArgumentException exception) {
            throw new ApiException(422, "CONFIG_INVALID", exception.getMessage());
        }
    }

    @GET
    @Path("/{id}/revisions")
    public WorkflowDto.RevisionEnvelope revisions(
            @PathParam("id") String id,
            @QueryParam("project") String project,
            @QueryParam("limit") String limit) {
        var resolved = Projects.resolve(project);
        var count = limit(limit);
        List<WorkflowDto.Revision> revisions =
                io(() -> store.listRevisions(resolved.id(), id, count)).stream()
                        .map(WorkflowDto::revision)
                        .toList();
        return new WorkflowDto.RevisionEnvelope(
                "workflowRevisions", WorkflowDto.project(resolved), id, revisions);
    }

    private static WorkflowDto.Envelope envelope(
            io.github.devpulse.storage.ProjectRecord project, WorkflowDto.Detail workflow) {
        return new WorkflowDto.Envelope("workflow", WorkflowDto.project(project), workflow);
    }

    private static int revisionNumber(String value) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException exception) {
            throw new ApiException(400, "USAGE", "revision must be an integer.");
        }
    }

    private static int limit(String value) {
        if (value == null || value.isBlank()) {
            return DEFAULT_REVISIONS;
        }
        try {
            return Math.clamp(Integer.parseInt(value), 1, MAX_REVISIONS);
        } catch (NumberFormatException exception) {
            throw new ApiException(400, "USAGE", "limit must be an integer.");
        }
    }

    @FunctionalInterface
    private interface Io<T> {
        T get() throws IOException;
    }

    private static <T> T io(Io<T> action) {
        try {
            return action.get();
        } catch (IOException exception) {
            throw new ApiException(500, "INFRASTRUCTURE", exception.getMessage());
        }
    }
}
