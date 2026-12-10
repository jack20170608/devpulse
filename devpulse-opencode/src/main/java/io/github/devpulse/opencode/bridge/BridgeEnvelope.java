package io.github.devpulse.opencode.bridge;

import tools.jackson.databind.JsonNode;

/** One command or event crossing the host/sandbox file bridge. */
public record BridgeEnvelope(
        int v, String id, String kind, String channel, String session, Long seq, JsonNode data) {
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
    }

    public static BridgeEnvelope command(
            String id, String kind, String channel, String session, JsonNode data) {
        return new BridgeEnvelope(VERSION, id, kind, channel, session, null, data);
    }

    public static BridgeEnvelope event(
            String id, String kind, String channel, String session, long seq, JsonNode data) {
        return new BridgeEnvelope(VERSION, id, kind, channel, session, seq, data);
    }
}
