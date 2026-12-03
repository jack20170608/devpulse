package io.github.devpulse.server;

import io.muserver.MuHandler;
import io.muserver.MuRequest;
import io.muserver.MuResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/** Serves the local run dashboard after browser authentication. */
public final class RootHandler implements MuHandler {
    private static final String PAGE = loadPage();

    private static String loadPage() {
        try (var stream =
                Objects.requireNonNull(
                        RootHandler.class.getResourceAsStream("/dashboard.html"),
                        "Missing dashboard.html")) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new IllegalStateException("Cannot load dashboard.", exception);
        }
    }

    @Override
    public boolean handle(MuRequest request, MuResponse response) throws IOException {
        var path = request.uri().getPath();
        if (!"/".equals(path) && !"/index.html".equals(path)) {
            return false;
        }
        response.contentType("text/html; charset=utf-8");
        response.status(200);
        response.write(PAGE);
        return true;
    }
}
