package io.github.devpulse.server;

import com.fasterxml.jackson.annotation.JsonInclude;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.jakarta.rs.json.JacksonJsonProvider;

/**
 * The one JSON configuration.
 *
 * <p>Bodies are records whose component names are the HTTP contract; the mapper omits null fields,
 * which is how an absent optional field stays absent instead of becoming an explicit {@code null}.
 */
final class Json {
    static final JsonMapper MAPPER =
            JsonMapper.builder()
                    .changeDefaultPropertyInclusion(
                            inclusion -> inclusion.withValueInclusion(JsonInclude.Include.NON_NULL))
                    .build();

    /** The JAX-RS reader and writer MuServer registers for both directions. */
    static final JacksonJsonProvider PROVIDER = new JacksonJsonProvider(MAPPER);

    private Json() {}

    static String write(Object value) {
        return MAPPER.writeValueAsString(value);
    }
}
