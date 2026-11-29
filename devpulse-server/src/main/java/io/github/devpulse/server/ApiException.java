package io.github.devpulse.server;

import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/**
 * A failure that already knows its HTTP status and error code.
 *
 * <p>Resources throw it without repeating a response-building block; the bootstrap maps it to the
 * standard error envelope. A precondition failure also carries the current {@code ETag} so the
 * caller can retry without an extra read.
 */
final class ApiException extends RuntimeException {
    private final int status;
    private final String code;
    private final Integer currentRevision;
    private final String currentHash;
    private final String etag;

    ApiException(int status, String code, String message) {
        this(status, code, message, null, null, null);
    }

    ApiException(
            int status, String code, String message, Integer currentRevision, String currentHash) {
        this(status, code, message, currentRevision, currentHash, null);
    }

    ApiException(
            int status,
            String code,
            String message,
            Integer currentRevision,
            String currentHash,
            String etag) {
        super(message);
        this.status = status;
        this.code = code;
        this.currentRevision = currentRevision;
        this.currentHash = currentHash;
        this.etag = etag;
    }

    Response response() {
        var body = new ErrorEnvelope.ErrorBody(code, getMessage(), currentRevision, currentHash);
        var builder =
                Response.status(status)
                        .type(MediaType.APPLICATION_JSON)
                        .entity(new ErrorEnvelope(body));
        if (etag != null) {
            builder.header("ETag", etag);
        }
        return builder.build();
    }
}
