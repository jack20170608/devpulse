package io.github.devpulse.opencode.bridge;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.nio.charset.StandardCharsets;
import tools.jackson.databind.json.JsonMapper;

/** JSON encoding for bridge records. */
public final class BridgeCodec {
    private static final JsonMapper MAPPER =
            JsonMapper.builder()
                    .changeDefaultPropertyInclusion(
                            inclusion -> inclusion.withValueInclusion(JsonInclude.Include.NON_NULL))
                    .build();

    private BridgeCodec() {}

    public static byte[] encode(BridgeEnvelope envelope) {
        return MAPPER.writeValueAsString(envelope).getBytes(StandardCharsets.UTF_8);
    }

    public static BridgeEnvelope decode(byte[] payload) {
        return MAPPER.readValue(new String(payload, StandardCharsets.UTF_8), BridgeEnvelope.class);
    }
}
