package io.github.devpulse.server;

import io.muserver.MuHandler;
import io.muserver.MuRequest;
import io.muserver.MuResponse;
import java.io.IOException;

/**
 * A placeholder landing page for an authenticated browser session.
 *
 * <p>It exists so the token flow ends on a real page instead of a bare 404; the read-only UI from
 * the server API design will replace it later.
 */
public final class RootHandler implements MuHandler {
    private static final String PAGE =
            """
            <!doctype html>
            <html lang="en">
            <head><meta charset="utf-8"><title>devpulse</title></head>
            <body>
            <h1>devpulse server</h1>
            <p>The server is running. This browser session is authenticated.</p>
            <p><a href="/api/health">/api/health</a> · <a href="/api/workflows">/api/workflows</a></p>
            </body>
            </html>
            """;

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
