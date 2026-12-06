package io.github.devpulse.server;

import io.muserver.MuHandler;
import io.muserver.MuRequest;
import io.muserver.MuResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/** Serves the local run dashboard after browser authentication. */
public final class RootHandler implements MuHandler {
    private static final String PAGE = load("/dashboard.html");
    private static final String LOGO = load("/devpulse-logo.svg");

    private static String load(String resource) {
        try (var stream =
                Objects.requireNonNull(
                        RootHandler.class.getResourceAsStream(resource), "Missing " + resource)) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new IllegalStateException("Cannot load " + resource + ".", exception);
        }
    }

    @Override
    public boolean handle(MuRequest request, MuResponse response) throws IOException {
        var path = request.uri().getPath();
        if ("/logo.svg".equals(path) || "/favicon.svg".equals(path)) {
            response.contentType("image/svg+xml");
            response.status(200);
            response.write(LOGO);
            return true;
        }
        if (!"/".equals(path) && !"/index.html".equals(path)) {
            return false;
        }
        response.contentType("text/html; charset=utf-8");
        response.status(200);
        response.write(PAGE);
        return true;
    }
}
