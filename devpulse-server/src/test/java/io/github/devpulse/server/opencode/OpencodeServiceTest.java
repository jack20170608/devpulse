package io.github.devpulse.server.opencode;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.opencode.bridge.OpencodeApi;
import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

class OpencodeServiceTest {
    @Test
    void storesPermissionEventsAndReplies(@TempDir Path root) throws Exception {
        var fake = new FakeApi();
        var config =
                new OpencodeConfig(
                        OpencodeConfig.Mode.DIRECT,
                        URI.create("http://127.0.0.1:1"),
                        "secret",
                        root);
        try (var service = new OpencodeService(config, ignored -> fake)) {
            var session = service.create(new OpencodeService.CreateRequest("demo", "/tmp", null));
            assertThat(session.opencodeSessionId()).isEqualTo("ses-1");

            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (service.permissions().isEmpty() && System.nanoTime() < deadline) {
                Thread.sleep(20);
            }
            assertThat(service.permissions()).hasSize(1);
            assertThat(service.permissions().getFirst().requestId()).isEqualTo("per-1");

            service.replyPermission(
                    session.id(), "per-1", new OpencodeService.ReplyRequest("once", null));
            assertThat(fake.replied.await(2, TimeUnit.SECONDS)).isTrue();
            assertThat(service.events(session.id(), 0, 10))
                    .anyMatch(event -> "permission.asked".equals(event.kind()));
        }
    }

    private static final class FakeApi implements OpencodeApi {
        private final CountDownLatch replied = new CountDownLatch(1);

        @Override
        public SessionInfo createSession(String title, String directory) {
            return new SessionInfo("ses-1", title);
        }

        @Override
        public void prompt(String sessionId, String text, List<String> files, String delivery) {}

        @Override
        public void interrupt(String sessionId) {}

        @Override
        public List<PermissionRequest> permissions(String sessionId) {
            return List.of();
        }

        @Override
        public void replyPermission(
                String sessionId, String requestId, String decision, String message) {
            replied.countDown();
        }

        @Override
        public JsonNode info() {
            return JsonNodeFactory.instance.objectNode();
        }

        @Override
        public void follow(
                String sessionId,
                long after,
                Consumer<SseEvent> consumer,
                BooleanSupplier running) {
            consumer.accept(
                    new SseEvent(
                            "message",
                            "{\"type\":\"permission.asked\",\"data\":{\"id\":\"per-1\","
                                    + "\"sessionID\":\"ses-1\",\"action\":\"bash\","
                                    + "\"resources\":[\"ls\"]}}"));
            try {
                Thread.sleep(200);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
