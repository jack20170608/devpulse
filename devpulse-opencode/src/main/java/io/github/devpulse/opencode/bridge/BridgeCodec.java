package io.github.devpulse.opencode.bridge;

import com.fasterxml.jackson.annotation.JsonInclude;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** JSON encoding for bridge records. */
public final class BridgeCodec {
    static final JsonMapper MAPPER =
            JsonMapper.builder()
                    .changeDefaultPropertyInclusion(
                            inclusion -> inclusion.withValueInclusion(JsonInclude.Include.NON_NULL))
                    .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .build();

    private BridgeCodec() {}

    public static byte[] encode(BridgeEnvelope envelope) {
        return MAPPER.writeValueAsBytes(envelope);
    }

    public static BridgeEnvelope decode(byte[] payload) {
        var node = MAPPER.readTree(payload);
        var version = node.path("v");
        if (!version.isIntegralNumber() || !version.canConvertToInt()) {
            throw new IllegalArgumentException("missing or invalid bridge version");
        }
        if (version.asInt() != BridgeEnvelope.VERSION) {
            throw new IllegalArgumentException("unsupported bridge version " + version.asInt());
        }
        return MAPPER.treeToValue(node, BridgeEnvelope.class);
    }
}
