package io.github.devpulse.server.http;

/**
 * The uniform error body: {@code {"error":{"code","message",...}}}.
 *
 * <p>The conflict-specific fields are null on ordinary errors and omitted by the mapper.
 */
public record ErrorEnvelope(ErrorBody error) {
    public record ErrorBody(
            String code, String message, Integer currentRevision, String currentHash) {}
}
