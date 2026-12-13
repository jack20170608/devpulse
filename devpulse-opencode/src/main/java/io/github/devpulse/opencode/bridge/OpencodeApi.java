package io.github.devpulse.opencode.bridge;

import java.io.IOException;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import tools.jackson.databind.JsonNode;

/** The slice of the opencode server API the bridge needs. */
public interface OpencodeApi {
    SessionInfo createSession(String title, String directory)
            throws IOException, InterruptedException;

    void prompt(String sessionId, String text, List<String> files, String delivery)
            throws IOException, InterruptedException;

    void interrupt(String sessionId) throws IOException, InterruptedException;

    List<PermissionRequest> permissions(String sessionId) throws IOException, InterruptedException;

    void replyPermission(String sessionId, String requestId, String decision, String message)
            throws IOException, InterruptedException;

    JsonNode info() throws IOException, InterruptedException;

    void follow(
            String sessionId,
            String directory,
            StreamReady ready,
            Consumer<SseEvent> consumer,
            BooleanSupplier running)
            throws IOException, InterruptedException;

    @FunctionalInterface
    interface StreamReady {
        void connected() throws IOException, InterruptedException;
    }

    record SessionInfo(String id, String title) {}

    record PermissionRequest(
            String id,
            String sessionId,
            String action,
            List<String> resources,
            JsonNode metadata,
            JsonNode source,
            String message) {}

    record SseEvent(String event, String data) {}
}
