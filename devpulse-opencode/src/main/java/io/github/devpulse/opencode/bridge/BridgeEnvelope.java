package io.github.devpulse.opencode.bridge;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

/** One command or event crossing the host/sandbox file bridge. */
@JsonIgnoreProperties("seq")
public record BridgeEnvelope(
        int v,
        String id,
        String kind,
        String channel,
        String session,
        String replyTo,
        Long expiresAt,
        JsonNode data) {
    public static final int VERSION = 1;

    public BridgeEnvelope {
        if (v != VERSION) {
            throw new IllegalArgumentException("unsupported bridge version " + v);
        }
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("id must not be blank");
        }
        if (kind == null || kind.isBlank()) {
            throw new IllegalArgumentException("kind must not be blank");
        }
        if (channel == null || channel.isBlank()) {
            throw new IllegalArgumentException("channel must not be blank");
        }
        if (data == null || data.isNull()) {
            data = JsonNodeFactory.instance.objectNode();
        }
    }

    public static BridgeEnvelope command(
            String id, String kind, String channel, String session, JsonNode data) {
        return command(id, kind, channel, session, null, data);
    }

    static BridgeEnvelope command(
            String id, String kind, String channel, String session, Long expiresAt, JsonNode data) {
        return new BridgeEnvelope(VERSION, id, kind, channel, session, null, expiresAt, data);
    }

    public static BridgeEnvelope event(
            String id, String kind, String channel, String session, String replyTo, JsonNode data) {
        return new BridgeEnvelope(VERSION, id, kind, channel, session, replyTo, null, data);
    }
}
