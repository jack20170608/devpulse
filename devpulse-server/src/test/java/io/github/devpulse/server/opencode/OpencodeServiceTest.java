package io.github.devpulse.server.opencode;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.opencode.bridge.FileBridgeChannel;
import io.github.devpulse.opencode.bridge.OpencodeApi;
import io.github.devpulse.opencode.bridge.SandboxShim;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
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
        var config = config(OpencodeConfig.Mode.DIRECT, root);
        try (var service = new OpencodeService(config, ignored -> fake)) {
            var session =
                    service.create(new OpencodeService.CreateRequest("demo", "/tmp", null, null));
            assertThat(session.opencodeSessionId()).isEqualTo("ses-1");
            assertThat(service.list().getFirst().workspace()).isEqualTo("/tmp");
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
            service.prompt(session.id(), new OpencodeService.PromptRequest("你好", null, null));
            assertThat(service.events(session.id(), 0, 10))
                    .filteredOn(event -> event.kind().equals("chat.user"))
                    .extracting(event -> event.data().path("text").asText())
                    .containsExactly("你好");
        }
    }

    @Test
    void bridgeRecoversPendingApprovalWithoutAnSseEvent(@TempDir Path root) throws Exception {
        var fake = new FakeApi();
        fake.missedEvent = true;
        var config = config(OpencodeConfig.Mode.BRIDGE, root);
        var shim =
                new SandboxShim(
                        FileBridgeChannel.open(root, "recovery", FileBridgeChannel.Role.SANDBOX),
                        fake);
        var worker =
                new FutureTask<Void>(() -> {
                    shim.run();
                    return null;
                });
        Thread.ofVirtual().start(worker);
        try (shim;
                var service = new OpencodeService(config)) {
            var request =
                    new OpencodeService.CreateRequest("demo", "/sandbox", "recovery", "/host");
            var session = service.create(request);
            assertThat(service.list().getFirst().workspace()).isEqualTo("/host");
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (service.permissions().isEmpty() && System.nanoTime() < deadline) {
                Thread.sleep(20);
            }
            assertThat(service.permissions())
                    .extracting(OpencodeService.PermissionView::requestId)
                    .containsExactly("missed");
            assertThat(service.events(session.id(), 0, 10)).isEmpty();
        } finally {
            worker.get(5, TimeUnit.SECONDS);
        }
    }

    private static OpencodeConfig config(OpencodeConfig.Mode mode, Path root) {
        return new OpencodeConfig(mode, URI.create("http://127.0.0.1:1"), "secret", root);
    }

    private static final class FakeApi implements OpencodeApi {
        private final CountDownLatch replied = new CountDownLatch(1);
        private final AtomicInteger snapshots = new AtomicInteger();
        private boolean missedEvent;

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
            if (missedEvent && snapshots.incrementAndGet() > 1) {
                var empty = JsonNodeFactory.instance.objectNode();
                return List.of(
                        new PermissionRequest(
                                "missed", sessionId, "bash", List.of(), empty, empty, null));
            }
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
                String directory,
                StreamReady ready,
                Consumer<SseEvent> consumer,
                BooleanSupplier running)
                throws IOException, InterruptedException {
            ready.connected();
            if (missedEvent) {
                return;
            }
            consumer.accept(
                    new SseEvent(
                            "message",
                            "{\"type\":\"permission.asked\",\"data\":{\"id\":\"per-1\","
                                    + "\"sessionID\":\"ses-1\",\"action\":\"bash\","
                                    + "\"resources\":[\"ls\"]}}"));
            Thread.sleep(200);
        }
    }
}
