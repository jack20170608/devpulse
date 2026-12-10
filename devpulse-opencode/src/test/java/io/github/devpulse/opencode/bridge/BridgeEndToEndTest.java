package io.github.devpulse.opencode.bridge;

import static org.assertj.core.api.Assertions.assertThat;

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

class BridgeEndToEndTest {
    @Test
    void hostAndShimExchangeSessionPromptAndEvents(@TempDir Path root) throws Exception {
        var api = new FakeApi();
        var channel = FileBridgeChannel.open(root, "ch-e2e", FileBridgeChannel.Role.SANDBOX);
        var shim = new SandboxShim(channel, api);
        var thread =
                Thread.ofVirtual()
                        .start(() -> {
                            try {
                                shim.run();
                            } catch (InterruptedException interrupted) {
                                Thread.currentThread().interrupt();
                            }
                        });
        try (HostBridge host = HostBridge.open(root, "ch-e2e")) {
            assertThat(host.createSession("demo", "/workspace")).isEqualTo("ses-1");
            host.prompt("hello", List.of(), "steer");
            assertThat(api.prompt.await(5, TimeUnit.SECONDS)).isTrue();

            BridgeEnvelope permission = null;
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (permission == null && System.nanoTime() < deadline) {
                var batch = host.receive();
                for (BridgeEnvelope event : batch.envelopes()) {
                    if ("opencode.event".equals(event.kind())
                            && "permission.asked".equals(event.data().path("type").asText())) {
                        permission = event;
                    }
                }
                host.commit(batch);
                Thread.sleep(20);
            }
            assertThat(permission).isNotNull();
            assertThat(permission.data().path("data").path("id").asText()).isEqualTo("per-1");
        } finally {
            shim.close();
            thread.interrupt();
        }
    }

    private static final class FakeApi implements OpencodeApi {
        private final CountDownLatch prompt = new CountDownLatch(1);

        @Override
        public SessionInfo createSession(String title, String directory) {
            return new SessionInfo("ses-1", title);
        }

        @Override
        public void prompt(String sessionId, String text, List<String> files, String delivery) {
            prompt.countDown();
        }

        @Override
        public void interrupt(String sessionId) {}

        @Override
        public List<PermissionRequest> permissions(String sessionId) {
            return List.of();
        }

        @Override
        public void replyPermission(
                String sessionId, String requestId, String decision, String message) {}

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
                Thread.sleep(50);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
