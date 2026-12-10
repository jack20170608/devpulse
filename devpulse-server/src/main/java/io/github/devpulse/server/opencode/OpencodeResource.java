package io.github.devpulse.server.opencode;

import io.github.devpulse.server.http.ApiException;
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
import java.util.List;

/** Host API for opencode sessions, events and permission decisions. */
@Path("/api/opencode")
@Produces(MediaType.APPLICATION_JSON)
public final class OpencodeResource {
    private final OpencodeService service;

    public OpencodeResource(OpencodeService service) {
        this.service = service;
    }

    @GET
    @Path("/status")
    public OpencodeService.Status status() {
        return service.status();
    }

    @GET
    @Path("/sessions")
    public List<OpencodeService.SessionView> sessions() {
        return service.list();
    }

    @POST
    @Path("/sessions")
    @Consumes(MediaType.APPLICATION_JSON)
    public Response create(OpencodeService.CreateRequest request) {
        try {
            return Response.status(201).entity(service.create(request)).build();
        } catch (IllegalArgumentException | IllegalStateException exception) {
            throw failure(exception);
        }
    }

    @POST
    @Path("/sessions/{id}/prompt")
    @Consumes(MediaType.APPLICATION_JSON)
    public Response prompt(@PathParam("id") String id, OpencodeService.PromptRequest request) {
        try {
            service.prompt(id, request);
            return Response.accepted().build();
        } catch (IllegalArgumentException | IllegalStateException exception) {
            throw failure(exception);
        }
    }

    @POST
    @Path("/sessions/{id}/interrupt")
    public Response interrupt(@PathParam("id") String id) {
        try {
            service.interrupt(id);
            return Response.accepted().build();
        } catch (IllegalArgumentException | IllegalStateException exception) {
            throw failure(exception);
        }
    }

    @GET
    @Path("/sessions/{id}/events")
    public List<OpencodeService.EventView> events(
            @PathParam("id") String id,
            @QueryParam("after") @DefaultValue("0") long after,
            @QueryParam("limit") @DefaultValue("200") int limit) {
        try {
            return service.events(id, after, limit);
        } catch (IllegalArgumentException exception) {
            throw failure(exception);
        }
    }

    @GET
    @Path("/permissions")
    public List<OpencodeService.PermissionView> permissions() {
        return service.permissions();
    }

    @POST
    @Path("/sessions/{id}/permissions/{requestId}/reply")
    @Consumes(MediaType.APPLICATION_JSON)
    public Response reply(
            @PathParam("id") String id,
            @PathParam("requestId") String requestId,
            OpencodeService.ReplyRequest request) {
        try {
            service.replyPermission(id, requestId, request);
            return Response.noContent().build();
        } catch (IllegalArgumentException | IllegalStateException exception) {
            throw failure(exception);
        }
    }

    @POST
    @Path("/mode")
    @Consumes(MediaType.APPLICATION_JSON)
    public OpencodeService.Status mode(OpencodeService.ModeRequest request) {
        if (request == null || request.mode() == null) {
            throw new ApiException(400, "USAGE", "mode is required");
        }
        try {
            return service.setMode(request.mode());
        } catch (IllegalArgumentException exception) {
            throw new ApiException(400, "USAGE", exception.getMessage());
        }
    }

    private static ApiException failure(RuntimeException exception) {
        if (exception instanceof IllegalArgumentException) {
            return new ApiException(400, "USAGE", exception.getMessage());
        }
        return new ApiException(502, "OPENCODE_FAILED", exception.getMessage());
    }
}
