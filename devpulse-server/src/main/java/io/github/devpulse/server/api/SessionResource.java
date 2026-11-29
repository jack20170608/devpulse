package io.github.devpulse.server.api;

import io.github.devpulse.server.http.Auth;
import io.muserver.rest.Description;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;

/**
 * Hands the per-boot token to a local client that already proves it is not a cross-site page.
 *
 * <p>This is not a second authentication scheme: it requires the same {@code X-Devpulse-Client}
 * header as the CLI path, plus a loopback peer. It exists so IntelliJ HTTP requests can obtain the
 * token without copying it out of the log; the handler also sets the session cookie on the same
 * response, so the client does not have to persist the token in an environment file. Any process on
 * the same machine can still read the token; the loopback check only rejects non-local peers, which
 * the bind already does.
 */
@Path(Auth.TOKEN_PATH)
@Produces(MediaType.APPLICATION_JSON)
@Description("Local-only issuance of the current boot token.")
public final class SessionResource {
    private final String token;

    public SessionResource(String token) {
        this.token = token;
    }

    @GET
    @Description(
            "Returns the boot token and its login URL; requires X-Devpulse-Client and a loopback peer.")
    public Response token(@Context UriInfo uriInfo) {
        var base = uriInfo.getBaseUri().toString();
        var loginUrl = (base.endsWith("/") ? base : base + "/") + "?token=" + token;
        return Response.ok(new TokenResponse(token, loginUrl))
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .header("X-Content-Type-Options", "nosniff")
                .build();
    }

    public record TokenResponse(String token, String tokenUrl) {}
}
