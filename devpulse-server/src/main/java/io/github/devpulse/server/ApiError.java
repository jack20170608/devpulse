package io.github.devpulse.server;

/**
 * A failure the routing layer already knows how to render: the HTTP status and the error code come
 * from the throw site, so handlers stay linear instead of repeating an error branch after every
 * lookup.
 */
final class ApiError extends RuntimeException {
    private final int status;
    private final String code;

    ApiError(int status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    int status() {
        return status;
    }

    String code() {
        return code;
    }
}
