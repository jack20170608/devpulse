package io.github.devpulse.server;

import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/**
 * A failure that already knows its HTTP status and error code.
 *
 * <p>Resources throw it without repeating a response-building block; the routing layer maps it to
 * the standard error envelope.
 */
final class ApiException extends RuntimeException {
    private final int status;
    private final String code;
    private final Integer currentRevision;
    private final String currentHash;

    ApiException(int status, String code, String message) {
        this(status, code, message, null, null);
    }

    ApiException(
            int status, String code, String message, Integer currentRevision, String currentHash) {
        super(message);
        this.status = status;
        this.code = code;
        this.currentRevision = currentRevision;
        this.currentHash = currentHash;
    }

    Response response() {
        var body = new ErrorEnvelope.ErrorBody(code, getMessage(), currentRevision, currentHash);
        return Response.status(status)
                .type(MediaType.APPLICATION_JSON)
                .entity(new ErrorEnvelope(body))
                .build();
    }
}
