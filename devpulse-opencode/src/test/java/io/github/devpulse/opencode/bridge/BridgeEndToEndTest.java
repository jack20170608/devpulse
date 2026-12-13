package io.github.devpulse.opencode.bridge;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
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

class BridgeEndToEndTest {
    @Test
    void hostAndShimExchangeSessionPromptAndEvents(@TempDir Path root) throws Exception {
        var api = new FakeApi();
        var shim = shim(root, "ch-e2e", api);
        var thread = start(shim);
        try (shim;
                HostBridge host = HostBridge.open(root, "ch-e2e")) {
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
            thread.get(5, TimeUnit.SECONDS);
        }
    }

    @Test
    void restartRestoresBindingWithoutDuplicateCreate(@TempDir Path root) throws Exception {
        var api = new FakeApi();
        try (var host = FileBridgeChannel.open(root, "restart", FileBridgeChannel.Role.HOST)) {
            host.send(BridgeEnvelope.command("create", "session.create", "restart", null, null));
            var first = shim(root, "restart", api);
            var firstRun = start(first);
            try (first) {
                assertThat(api.firstFollow.await(5, TimeUnit.SECONDS)).isTrue();
            }
            firstRun.get(5, TimeUnit.SECONDS);
            Files.delete(
                    root.resolve(Path.of("sessions", "restart", "cursors", "SANDBOX.cursor.log")));
            host.send(BridgeEnvelope.command("prompt", "prompt", "restart", "ses-1", null));
            var second = shim(root, "restart", api);
            var secondRun = start(second);
            try (second) {
                assertThat(api.prompt.await(5, TimeUnit.SECONDS)).isTrue();
                assertThat(api.secondFollow.await(5, TimeUnit.SECONDS)).isTrue();
                assertThat(api.created.get()).isEqualTo(1);
                assertThat(host.receive().envelopes())
                        .filteredOn(event -> "create".equals(event.replyTo()))
                        .extracting(BridgeEnvelope::kind)
                        .containsExactly("session.created", "session.created");
            }
            secondRun.get(5, TimeUnit.SECONDS);
        }
    }

    private static SandboxShim shim(Path root, String id, OpencodeApi api) throws IOException {
        return new SandboxShim(
                FileBridgeChannel.open(root, id, FileBridgeChannel.Role.SANDBOX), api);
    }

    private static FutureTask<Void> start(SandboxShim shim) {
        var run =
                new FutureTask<Void>(() -> {
                    shim.run();
                    return null;
                });
        Thread.ofVirtual().start(run);
        return run;
    }

    private static final class FakeApi implements OpencodeApi {
        private final CountDownLatch prompt = new CountDownLatch(1);
        private final CountDownLatch firstFollow = new CountDownLatch(1);
        private final CountDownLatch secondFollow = new CountDownLatch(1);
        private final AtomicInteger followed = new AtomicInteger();
        private final AtomicInteger created = new AtomicInteger();

        @Override
        public SessionInfo createSession(String title, String directory) {
            created.incrementAndGet();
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
                String directory,
                StreamReady ready,
                Consumer<SseEvent> consumer,
                BooleanSupplier running)
                throws IOException, InterruptedException {
            ready.connected();
            int current = followed.incrementAndGet();
            (current == 1 ? firstFollow : secondFollow).countDown();
            consumer.accept(
                    new SseEvent(
                            "message",
                            "{\"type\":\"permission.asked\",\"data\":{\"id\":\"per-1\","
                                    + "\"sessionID\":\"ses-1\",\"action\":\"bash\","
                                    + "\"resources\":[\"ls\"]}}"));
            Thread.sleep(30_000);
        }
    }
}
