package io.github.devpulse.server.json;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.core.type.TypeReference;

/**
 * Guards the codec contract: dates are ISO-8601 text, generic reads keep their element type, and
 * null or blank input is rejected instead of silently returning null.
 */
class JsonTest {
    record Sample(String name, Instant at) {}

    @Test
    void serializesInstantsAsIsoText() {
        var json = Json.toJson(new Sample("build", Instant.parse("2026-11-29T00:00:00Z")));

        assertThat(json).contains("\"at\":\"2026-11-29T00:00:00Z\"");
        assertThat(json).doesNotContain("\"at\":1");
    }

    @Test
    void roundTripsThroughFromJson() {
        var sample = new Sample("build", Instant.parse("2026-11-29T00:00:00Z"));

        assertThat(Json.fromJson(Json.toJson(sample), Sample.class)).isEqualTo(sample);
    }

    @Test
    void readsAGenericList() {
        var json = "[{\"name\":\"a\",\"at\":\"2026-11-29T00:00:00Z\"}]";

        List<Sample> samples = Json.fromJson(json, new TypeReference<>() {});

        assertThat(samples).containsExactly(new Sample("a", Instant.parse("2026-11-29T00:00:00Z")));
    }

    @Test
    void rejectsNullAndBlankInsteadOfReturningNull() {
        assertThatThrownBy(() -> Json.toJson(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("value");
        assertThatThrownBy(() -> Json.fromJson("   ", Sample.class))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("json");
        assertThatThrownBy(() -> Json.parse(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("json");
    }

    @Test
    void parsesATreeForFieldInspection() {
        assertThat(Json.parse("{\"a\":1}").get("a").asInt()).isEqualTo(1);
    }
}
