package io.github.devpulse.opencode.bridge;

import static io.github.devpulse.opencode.bridge.FileBridgeChannel.Role.HOST;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.node.JsonNodeFactory;

class FileBridgeChannelTest {
    @Test
    void acceptsSharedRootAndCreatesPrivateBridgeDirectories(@TempDir Path temp) throws Exception {
        Path root = temp.resolve("private-bridge");
        Files.createDirectories(root);
        boolean posix = Files.getFileAttributeView(root, PosixFileAttributeView.class) != null;
        if (posix) {
            Files.setPosixFilePermissions(root, PosixFilePermissions.fromString("rwxrwx---"));
        }
        try (var host = FileBridgeChannel.open(root, "private", HOST)) {
            Path channelDirectory = root.resolve("sessions").resolve("private");
            assertThat(channelDirectory).isDirectory();
            if (posix) {
                assertThat(Files.getPosixFilePermissions(root))
                        .isEqualTo(PosixFilePermissions.fromString("rwxrwx---"));
                assertThat(Files.getPosixFilePermissions(root.resolve("sessions")))
                        .isEqualTo(PosixFilePermissions.fromString("rwx------"));
                assertThat(Files.getPosixFilePermissions(channelDirectory))
                        .isEqualTo(PosixFilePermissions.fromString("rwx------"));
            }
        }
    }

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
                            "cmd-1",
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

    @Test
    void openingReaderDoesNotCreateOrRecoverPeerLog(@TempDir Path root) throws Exception {
        Path inbound = root.resolve("sessions").resolve("ch-3").resolve("host-to-sandbox");
        try (var sandbox = FileBridgeChannel.open(root, "ch-3", FileBridgeChannel.Role.SANDBOX)) {
            assertThat(inbound).doesNotExist();
        }
        try (var host = FileBridgeChannel.open(root, "ch-3", FileBridgeChannel.Role.HOST)) {
            host.send(BridgeEnvelope.command("cmd-1", "ping", "ch-3", null, null));
            Path segment = inbound.resolve("00000000000000000000.log");
            Files.write(segment, new byte[] {1, 2, 3}, StandardOpenOption.APPEND);
            long sizeWithInFlightTail = Files.size(segment);
            try (var sandbox =
                    FileBridgeChannel.open(root, "ch-3", FileBridgeChannel.Role.SANDBOX)) {
                assertThat(Files.size(segment)).isEqualTo(sizeWithInFlightTail);
                var first = sandbox.receive();
                assertThat(first.envelopes())
                        .extracting(BridgeEnvelope::id)
                        .containsExactly("cmd-1");
                sandbox.commit(first);
                host.send(BridgeEnvelope.command("cmd-2", "ping", "ch-3", null, null));
                assertThat(sandbox.receive().envelopes())
                        .extracting(BridgeEnvelope::id)
                        .containsExactly("cmd-2");
            }
        }
    }

    @Test
    void isolatesBadEnvelopesAndCommitsOnlyProcessedRecords(@TempDir Path root) throws Exception {
        Path outbound = root.resolve("sessions").resolve("ch-4").resolve("sandbox-to-host");
        try (var writer = FileLog.open(outbound, 1024, true)) {
            writer.append("{\"v\":99}".getBytes(UTF_8));
            writer.append("not JSON".getBytes(UTF_8));
            writer.append(
                    BridgeCodec.encode(
                            BridgeEnvelope.event("last", "pong", "ch-4", null, null, null)));
        }
        try (var host = FileBridgeChannel.open(root, "ch-4", FileBridgeChannel.Role.HOST)) {
            var batch = host.receive();
            assertThat(batch.envelopes())
                    .extracting(BridgeEnvelope::kind)
                    .containsExactly("bridge.error", "bridge.error", "pong");
            assertThat(batch.envelopes().getFirst().data().path("message").asText())
                    .contains("unsupported bridge version 99");
            host.commit(batch.deliveries().getFirst());
        }
        try (var host = FileBridgeChannel.open(root, "ch-4", FileBridgeChannel.Role.HOST)) {
            var remaining = host.receive();
            assertThat(remaining.deliveries())
                    .extracting(FileBridgeChannel.Delivery::seq)
                    .containsExactly(1L, 2L);
            host.commit(remaining);
            assertThat(host.receive().envelopes()).isEmpty();
        }
    }
}
