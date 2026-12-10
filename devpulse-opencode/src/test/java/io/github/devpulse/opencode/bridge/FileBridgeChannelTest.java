package io.github.devpulse.opencode.bridge;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.node.JsonNodeFactory;

class FileBridgeChannelTest {
    @Test
    void sendsCommandsAndEventsInOppositeDirections(@TempDir Path root) throws Exception {
        try (FileBridgeChannel host =
                        FileBridgeChannel.open(root, "ch-1", FileBridgeChannel.Role.HOST);
                FileBridgeChannel sandbox =
                        FileBridgeChannel.open(root, "ch-1", FileBridgeChannel.Role.SANDBOX)) {
            var command =
                    BridgeEnvelope.command(
                            "cmd-1",
                            "prompt",
                            "ch-1",
                            null,
                            JsonNodeFactory.instance.objectNode().put("text", "hello"));
            host.send(command);
            var commandBatch = sandbox.receive();
            assertThat(commandBatch.envelopes())
                    .extracting(BridgeEnvelope::kind)
                    .containsExactly("prompt");
            sandbox.commit(commandBatch);

            var event =
                    BridgeEnvelope.event(
                            "evt-1",
                            "session.created",
                            "ch-1",
                            "ses-1",
                            1,
                            JsonNodeFactory.instance.objectNode().put("sessionId", "ses-1"));
            sandbox.send(event);
            var eventBatch = host.receive();
            assertThat(eventBatch.envelopes())
                    .extracting(BridgeEnvelope::kind)
                    .containsExactly("session.created");
            host.commit(eventBatch);
            assertThat(host.receive().envelopes()).isEmpty();
        }
    }

    @Test
    void survivesReopenWithCursor(@TempDir Path root) throws Exception {
        try (FileBridgeChannel host =
                FileBridgeChannel.open(root, "ch-2", FileBridgeChannel.Role.HOST)) {
            host.send(
                    BridgeEnvelope.command(
                            "cmd-1", "ping", "ch-2", null, JsonNodeFactory.instance.objectNode()));
            host.send(
                    BridgeEnvelope.command(
                            "cmd-2", "ping", "ch-2", null, JsonNodeFactory.instance.objectNode()));
        }
        try (FileBridgeChannel sandbox =
                FileBridgeChannel.open(root, "ch-2", FileBridgeChannel.Role.SANDBOX)) {
            var first = sandbox.receive();
            assertThat(first.envelopes()).hasSize(2);
            sandbox.commit(first);
            assertThat(sandbox.receive().envelopes()).isEmpty();
        }
    }
}
