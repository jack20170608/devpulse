package io.github.devpulse.server.json;

import com.fasterxml.jackson.annotation.JsonInclude;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.cfg.DateTimeFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.jakarta.rs.json.JacksonJsonProvider;

/**
 * The one JSON configuration and the small codec surface built on it.
 *
 * <p>Bodies are records whose component names are the HTTP contract; the mapper omits null fields,
 * which is how an absent optional field stays absent instead of becoming an explicit {@code null}.
 * Dates are {@link java.time.Instant} fields serialized as ISO-8601 strings, not epoch numbers, so
 * the wire format is pinned by this configuration rather than by the mapper's default.
 *
 * <p>The mapper is private on purpose: it is thread-safe only while nobody reconfigures it, and a
 * shared public {@code ObjectMapper} invites exactly that. Callers use {@link #toJson} and {@link
 * #fromJson}; the JAX-RS bridge gets {@link #provider()}.
 */
public final class Json {
    private static final JsonMapper MAPPER =
            JsonMapper.builder()
                    .changeDefaultPropertyInclusion(
                            inclusion -> inclusion.withValueInclusion(JsonInclude.Include.NON_NULL))
                    .disable(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS)
                    .build();

    private static final JacksonJsonProvider PROVIDER = new JacksonJsonProvider(MAPPER);

    private Json() {}

    /** The JAX-RS reader and writer MuServer registers for both directions. */
    public static JacksonJsonProvider provider() {
        return PROVIDER;
    }

    /**
     * Serialize a value.
     *
     * @throws IllegalArgumentException when {@code value} is null; an explicit null would make the
     *     caller's "no value" and "serialization result" indistinguishable
     * @throws tools.jackson.core.JacksonException when the value cannot be serialized
     */
    public static String toJson(Object value) {
        if (value == null) {
            throw new IllegalArgumentException("value must not be null");
        }
        return MAPPER.writeValueAsString(value);
    }

    /**
     * Deserialize one value.
     *
     * @throws IllegalArgumentException when {@code json} is null or blank
     * @throws tools.jackson.core.JacksonException when the text is not valid JSON or does not match
     */
    public static <T> T fromJson(String json, Class<T> type) {
        requireText(json);
        return MAPPER.readValue(json, type);
    }

    /** Deserialize a generic value such as a list. */
    public static <T> T fromJson(String json, TypeReference<T> type) {
        requireText(json);
        return MAPPER.readValue(json, type);
    }

    /** Parse a tree, used where the caller inspects fields instead of binding a type. */
    public static JsonNode parse(String json) {
        requireText(json);
        return MAPPER.readTree(json);
    }

    private static void requireText(String json) {
        if (json == null || json.isBlank()) {
            throw new IllegalArgumentException("json must not be blank");
        }
    }
}
