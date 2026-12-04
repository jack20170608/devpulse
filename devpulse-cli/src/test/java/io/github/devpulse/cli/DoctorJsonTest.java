package io.github.devpulse.cli;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.gson.JsonParser;
import io.github.devpulse.server.api.SystemResource;
import io.github.devpulse.server.json.Json;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Guards the {@code server doctor --format json} report. */
class DoctorJsonTest {

    @Test
    void reportsTheEnvironmentAndToolAvailability() {
        var report =
                new SystemResource.Doctor(
                        "doctor",
                        new SystemResource.Environment("Windows 11", "21.0.2", "bash"),
                        List.of(
                                new SystemResource.Tool("git", true, "/usr/bin/git"),
                                new SystemResource.Tool("docker", false, "")),
                        null,
                        List.of(new SystemResource.Check("storage.runs", true, "runs")),
                        "boot");

        var json = JsonParser.parseString(Json.toJson(report)).getAsJsonObject();

        assertThat(json.get("view").getAsString()).isEqualTo("doctor");
        assertThat(json.getAsJsonObject("environment").get("bash").getAsString()).isEqualTo("bash");
        var tools = json.getAsJsonArray("tools");
        assertThat(tools.get(0).getAsJsonObject().get("available").getAsBoolean()).isTrue();
        assertThat(tools.get(1).getAsJsonObject().get("available").getAsBoolean()).isFalse();
        assertThat(json.getAsJsonArray("checks").get(0).getAsJsonObject().get("name").getAsString())
                .isEqualTo("storage.runs");
    }
}
