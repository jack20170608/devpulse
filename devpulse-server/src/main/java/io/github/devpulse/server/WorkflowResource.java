package io.github.devpulse.server;

import io.github.devpulse.storage.JdbiRunStore;
import io.github.devpulse.storage.ProjectRecord;
import io.github.devpulse.storage.WorkflowConflictException;
import io.github.devpulse.storage.WorkflowRecord;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.io.IOException;
import java.util.List;

/**
 * The workflow registry endpoints: list, read a head or a revision, push a revision, list history.
 *
 * <p>Single-resource reads answer with an {@code ETag} (the content hash). A push may send {@code
 * If-Match}; a mismatch answers 412 with the current revision, hash and ETag. The older {@code
 * baseRevision} body field keeps its 409 conflict semantics during the transition.
 */
@Path("/api/workflows")
@Produces(MediaType.APPLICATION_JSON)
public final class WorkflowResource {
    private static final String ETAG = "ETag";
    private static final String IF_MATCH = "If-Match";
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
    public Response get(
            @PathParam("id") String id,
            @QueryParam("project") String project,
            @QueryParam("revision") String revision) {
        var resolved = Projects.resolve(project);
        if (revision != null && !revision.isBlank()) {
            return revisionResponse(resolved, id, revisionNumber(revision), revision);
        }
        var head =
                io(() -> store.findWorkflow(resolved.id(), id))
                        .orElseThrow(() ->
                                new ApiException(
                                        404, "TARGET_INVALID", "Workflow not found: " + id));
        return ok(envelope(resolved, WorkflowDto.detail(head)), head.contentHash());
    }

    @GET
    @Path("/{id}/revisions/{revision}")
    public Response getRevision(
            @PathParam("id") String id,
            @PathParam("revision") String revision,
            @QueryParam("project") String project) {
        var resolved = Projects.resolve(project);
        return revisionResponse(resolved, id, revisionNumber(revision), revision);
    }

    @PUT
    @Path("/{id}")
    @Consumes(MediaType.APPLICATION_JSON)
    public Response push(
            @PathParam("id") String id,
            WorkflowDto.PushRequest body,
            @QueryParam("project") String project,
            @HeaderParam(IF_MATCH) String ifMatch) {
        var path = body != null && body.project() != null ? body.project() : project;
        var resolved = Projects.resolve(path);
        Integer baseRevision = body == null ? null : body.baseRevision();
        if (ifMatch != null) {
            var current = io(() -> store.findWorkflow(resolved.id(), id));
            if (current.isEmpty() || !matches(ifMatch, current.get().contentHash())) {
                throw precondition(current.orElse(null));
            }
            // If-Match is authoritative; the body field is ignored when both are present.
            baseRevision = current.get().revision();
        }
        var requestedBase = baseRevision;
        try {
            var head =
                    io(() ->
                            store.push(
                                    resolved,
                                    id,
                                    body == null ? null : body.name(),
                                    body == null ? null : body.content(),
                                    requestedBase));
            return ok(envelope(resolved, WorkflowDto.detail(head)), head.contentHash());
        } catch (WorkflowConflictException exception) {
            if (ifMatch != null) {
                throw precondition(exception.current());
            }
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

    private Response revisionResponse(
            ProjectRecord project, String id, int number, String rawRevision) {
        var found =
                io(() -> store.findRevision(project.id(), id, number))
                        .orElseThrow(() ->
                                new ApiException(
                                        404,
                                        "TARGET_INVALID",
                                        "No revision " + rawRevision + " of " + id));
        return ok(envelope(project, WorkflowDto.detail(found)), found.contentHash());
    }

    private static Response ok(Object entity, String contentHash) {
        return Response.ok(entity).header(ETAG, etag(contentHash)).build();
    }

    private static String etag(String contentHash) {
        return "\"" + contentHash + "\"";
    }

    /** Whether an {@code If-Match} value names the current representation. */
    private static boolean matches(String ifMatch, String contentHash) {
        if (ifMatch == null) {
            return true;
        }
        if (contentHash == null) {
            return false;
        }
        for (var candidate : ifMatch.split(",")) {
            var token = candidate.trim();
            if (token.startsWith("W/")) {
                token = token.substring(2);
            }
            if (token.equals("*") || token.equals(etag(contentHash))) {
                return true;
            }
        }
        return false;
    }

    private static ApiException precondition(WorkflowRecord current) {
        if (current == null) {
            return new ApiException(
                    412, "PRECONDITION_FAILED", "No workflow exists to match If-Match.");
        }
        return new ApiException(
                412,
                "PRECONDITION_FAILED",
                "The workflow changed; If-Match does not match the current head.",
                current.revision(),
                current.contentHash(),
                etag(current.contentHash()));
    }

    private static WorkflowDto.Envelope envelope(ProjectRecord project, WorkflowDto.Detail detail) {
        return new WorkflowDto.Envelope("workflow", WorkflowDto.project(project), detail);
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
