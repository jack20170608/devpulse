package io.github.devpulse.opencode.bridge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.node.JsonNodeFactory;

class HostBridgeTest {
    @Test
    void matchesOnlyTheRequestedReplyAndLeavesEventsInTheLog(@TempDir Path root) throws Exception {
        try (var host = HostBridge.open(root, "handshake");
                var shim =
                        FileBridgeChannel.open(root, "handshake", FileBridgeChannel.Role.SANDBOX)) {
            shim.send(
                    BridgeEnvelope.event(
                            "stale",
                            "session.created",
                            "handshake",
                            "old",
                            "cmd-old",
                            JsonNodeFactory.instance.objectNode().put("sessionId", "old")));
            var create = createInBackground(host);
            var request = awaitCommand(shim);
            shim.send(
                    BridgeEnvelope.event(
                            "early", "opencode.event", "handshake", "new", null, null));
            shim.send(
                    BridgeEnvelope.event(
                            "current",
                            "session.created",
                            "handshake",
                            "new",
                            request.id(),
                            JsonNodeFactory.instance.objectNode().put("sessionId", "new")));
            shim.send(
                    BridgeEnvelope.event(
                            "later", "opencode.event", "handshake", "new", null, null));

            assertThat(create.get(5, TimeUnit.SECONDS)).isEqualTo("new");
            assertThat(host.receive().envelopes())
                    .extracting(BridgeEnvelope::id)
                    .containsExactly("stale", "early", "current", "later");
        }
    }

    @Test
    void reportsCorrelatedFailureInsteadOfWaitingForTimeout(@TempDir Path root) throws Exception {
        try (var host = HostBridge.open(root, "handshake");
                var shim =
                        FileBridgeChannel.open(root, "handshake", FileBridgeChannel.Role.SANDBOX)) {
            var create = createInBackground(host);
            var request = awaitCommand(shim);
            shim.send(
                    BridgeEnvelope.event(
                            "err",
                            "bridge.error",
                            "handshake",
                            null,
                            request.id(),
                            JsonNodeFactory.instance
                                    .objectNode()
                                    .put("message", "opencode unreachable")));
            var failure =
                    assertThrows(
                            java.util.concurrent.ExecutionException.class,
                            () -> create.get(5, TimeUnit.SECONDS));
            assertThat(failure.getCause())
                    .isInstanceOf(IOException.class)
                    .hasMessage("opencode unreachable");
        }
    }

    @Test
    void leavesAnExpiredRequestWhenTheShimWasOffline(@TempDir Path root) throws Exception {
        try (var host = HostBridge.open(root, "handshake");
                var shim =
                        FileBridgeChannel.open(root, "handshake", FileBridgeChannel.Role.SANDBOX);
                var worker = new SandboxShim(shim, null)) {
            var failure =
                    assertThrows(
                            IOException.class,
                            () -> host.createSession("demo", null, Duration.ofMillis(100)));
            assertThat(failure).hasMessageContaining("timed out");
            var request = awaitCommand(shim);
            var run =
                    new FutureTask<Void>(() -> {
                        worker.run();
                        return null;
                    });
            Thread.ofVirtual().start(run);
            try {
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (System.nanoTime() < deadline) {
                    var events = host.receive().envelopes();
                    if (!events.isEmpty()) {
                        var event = events.getFirst();
                        assertThat(event.kind()).isEqualTo("bridge.error");
                        assertThat(event.replyTo()).isEqualTo(request.id());
                        assertThat(event.data().path("message").asText()).contains("expired");
                        return;
                    }
                    Thread.sleep(10);
                }
                throw new AssertionError("shim did not reject the expired request");
            } finally {
                worker.close();
                run.get(5, TimeUnit.SECONDS);
            }
        }
    }

    private static FutureTask<String> createInBackground(HostBridge host) {
        var create = new FutureTask<>(() -> host.createSession("demo", null));
        Thread.ofVirtual().start(create);
        return create;
    }

    private static BridgeEnvelope awaitCommand(FileBridgeChannel shim) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            var commands = shim.receive().envelopes();
            if (!commands.isEmpty()) {
                return commands.getFirst();
            }
            Thread.sleep(10);
        }
        throw new AssertionError("host did not send a command");
    }
}
