package io.github.devpulse.server;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import io.muserver.MuResponse;
import java.io.IOException;
import java.util.function.Consumer;

/**
 * The one place that writes JSON responses.
 *
 * <p>Bodies are assembled as {@link JsonObject} trees rather than mapped from records: every field
 * is an explicit part of the HTTP contract, and the encoding stays free of reflection so it keeps
 * working under a future native image.
 */
final class ApiJson {
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    private ApiJson() {}

    static void write(MuResponse response, int status, JsonObject body) throws IOException {
        response.contentType("application/json");
        response.status(status);
        response.write(GSON.toJson(body));
    }

    /** Write the uniform error envelope. */
    static void error(MuResponse response, int status, String code, String message)
            throws IOException {
        error(response, status, code, message, null);
    }

    /**
     * The same envelope with fields the caller needs to act on, such as the revision that caused a
     * conflict.
     */
    static void error(
            MuResponse response,
            int status,
            String code,
            String message,
            Consumer<JsonObject> details)
            throws IOException {
        var error = new JsonObject();
        error.addProperty("code", code);
        error.addProperty("message", message);
        if (details != null) {
            details.accept(error);
        }
        var root = new JsonObject();
        root.add("error", error);
        write(response, status, root);
    }
}
