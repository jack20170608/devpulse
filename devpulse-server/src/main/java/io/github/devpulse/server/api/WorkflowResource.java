package io.github.devpulse.server.api;

import io.github.devpulse.server.ServerContext;
import io.github.devpulse.server.http.ApiException;
import io.github.devpulse.storage.WorkflowConflictException;
import io.github.devpulse.storage.jdbi.JdbiRunStore;
import io.github.devpulse.storage.model.WorkflowRecord;
import io.github.devpulse.storage.model.WorkspaceRecord;
import io.muserver.rest.Description;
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
 * <p>Single-resource reads answer with an {@code ETag} (the content hash). A push must send an HTTP
 * precondition: {@code If-Match} to replace the current head, or {@code If-None-Match: *} to create
 * a workflow that does not exist yet. A missing precondition answers 428; a failed one answers 412
 * with the current revision, hash and ETag.
 */
@Description("Workflow registry: list, read, push and inspect revisions.")
@Path("/api/workflows")
@Produces(MediaType.APPLICATION_JSON)
public final class WorkflowResource {
    private static final String ETAG = "ETag";
    private static final String IF_MATCH = "If-Match";
    private static final String IF_NONE_MATCH = "If-None-Match";
    private static final int DEFAULT_REVISIONS = 20;
    private static final int MAX_REVISIONS = 100;

    private final JdbiRunStore store;

    public WorkflowResource(ServerContext context) {
        this.store = context.store();
    }

    @GET
    @Description("Lists the workflows in a workspace.")
    public WorkflowDto.ListEnvelope list(@QueryParam("workspace") String workspace) {
        var resolved = Workspaces.resolve(workspace);
        List<WorkflowDto.Summary> workflows =
                io(() -> store.listWorkflows(resolved.id())).stream()
                        .map(WorkflowDto::summary)
                        .toList();
        return new WorkflowDto.ListEnvelope(
                "workflows", WorkflowDto.workspace(resolved), workflows);
    }

    @GET
    @Path("/{id}")
    @Description("Reads the current head or a numbered revision, with its ETag.")
    public Response get(
            @PathParam("id") String id,
            @QueryParam("workspace") String workspace,
            @QueryParam("revision") String revision) {
        var resolved = Workspaces.resolve(workspace);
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
    @Description("Reads one numbered revision.")
    public Response getRevision(
            @PathParam("id") String id,
            @PathParam("revision") String revision,
            @QueryParam("workspace") String workspace) {
        var resolved = Workspaces.resolve(workspace);
        return revisionResponse(resolved, id, revisionNumber(revision), revision);
    }

    @PUT
    @Path("/{id}")
    @Consumes(MediaType.APPLICATION_JSON)
    @Description("Pushes a revision; requires If-Match or If-None-Match: *.")
    public Response push(
            @PathParam("id") String id,
            WorkflowDto.PushRequest body,
            @QueryParam("workspace") String workspace,
            @HeaderParam(IF_MATCH) String ifMatch,
            @HeaderParam(IF_NONE_MATCH) String ifNoneMatch) {
        var path = body != null && body.workspace() != null ? body.workspace() : workspace;
        var resolved = Workspaces.resolve(path);
        var current = io(() -> store.findWorkflow(resolved.id(), id));
        var expectedRevision = expectedRevision(current, ifMatch, ifNoneMatch);
        try {
            var head =
                    io(() ->
                            store.push(
                                    resolved,
                                    id,
                                    body == null ? null : body.name(),
                                    body == null ? null : body.content(),
                                    expectedRevision));
            return ok(envelope(resolved, WorkflowDto.detail(head)), head.contentHash());
        } catch (WorkflowConflictException exception) {
            throw precondition(exception.current());
        } catch (IllegalArgumentException exception) {
            throw new ApiException(422, "CONFIG_INVALID", exception.getMessage());
        }
    }

    /**
     * The revision a push may replace, derived from the HTTP preconditions.
     *
     * <p>{@code If-Match} names the current representation; {@code If-None-Match: *} allows
     * creation only. A missing precondition is refused rather than defaulting to last-writer-wins.
     */
    private static int expectedRevision(
            java.util.Optional<WorkflowRecord> current, String ifMatch, String ifNoneMatch) {
        if (ifMatch != null) {
            if (current.isEmpty() || !matches(ifMatch, current.get().contentHash())) {
                throw precondition(current.orElse(null));
            }
            return current.get().revision();
        }
        if (ifNoneMatch != null) {
            if (!ifNoneMatch.trim().equals("*")) {
                throw new ApiException(400, "USAGE", "If-None-Match must be * for creation.");
            }
            if (current.isPresent()) {
                throw precondition(current.get());
            }
            return 0;
        }
        throw new ApiException(
                428,
                "PRECONDITION_REQUIRED",
                "PUT requires If-Match (update) or If-None-Match: * (create).");
    }

    @GET
    @Path("/{id}/revisions")
    @Description("Lists recent revisions, newest first.")
    public WorkflowDto.RevisionEnvelope revisions(
            @PathParam("id") String id,
            @QueryParam("workspace") String workspace,
            @QueryParam("limit") String limit) {
        var resolved = Workspaces.resolve(workspace);
        var count = limit(limit);
        List<WorkflowDto.Revision> revisions =
                io(() -> store.listRevisions(resolved.id(), id, count)).stream()
                        .map(WorkflowDto::revision)
                        .toList();
        return new WorkflowDto.RevisionEnvelope(
                "workflowRevisions", WorkflowDto.workspace(resolved), id, revisions);
    }

    private Response revisionResponse(
            WorkspaceRecord workspace, String id, int number, String rawRevision) {
        var found =
                io(() -> store.findRevision(workspace.id(), id, number))
                        .orElseThrow(() ->
                                new ApiException(
                                        404,
                                        "TARGET_INVALID",
                                        "No revision " + rawRevision + " of " + id));
        return ok(envelope(workspace, WorkflowDto.detail(found)), found.contentHash());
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

    private static WorkflowDto.Envelope envelope(
            WorkspaceRecord workspace, WorkflowDto.Detail detail) {
        return new WorkflowDto.Envelope("workflow", WorkflowDto.workspace(workspace), detail);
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
