package io.github.devpulse.server.http;

import io.github.devpulse.server.json.Json;
import io.muserver.MuHandler;
import io.muserver.MuRequest;
import io.muserver.MuResponse;
import java.io.IOException;

/**
 * Rejects a request before any resource sees it when the Host header does not name this server or
 * the client header is missing.
 *
 * <p>Registered before the REST handler; returning {@code true} ends the chain, {@code false}
 * passes the request on.
 */
public final class AuthHandler implements MuHandler {
    @Override
    public boolean handle(MuRequest request, MuResponse response) throws IOException {
        if (!Auth.hostAllowed(request.headers().get("Host"), request.serverURI().getPort())) {
            write(response, 400, "BAD_HOST", "The Host header does not name this server.");
            return true;
        }
        if (!Auth.clientHeader(request.headers().get(Auth.CLIENT_HEADER))) {
            write(
                    response,
                    403,
                    "CLIENT_HEADER_REQUIRED",
                    "Send " + Auth.CLIENT_HEADER + " to identify the client.");
            return true;
        }
        return false;
    }

    private static void write(MuResponse response, int status, String code, String message)
            throws IOException {
        response.contentType("application/json");
        response.status(status);
        response.write(
                Json.toJson(
                        new ErrorEnvelope(new ErrorEnvelope.ErrorBody(code, message, null, null))));
    }
}
