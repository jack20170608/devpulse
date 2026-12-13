package io.github.devpulse.server.opencode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.net.URI;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class OpencodeEndpointTest {
    @Test
    void invalidDirectEndpointDoesNotLeaveARegisteredSession(@TempDir Path root) {
        var config =
                new OpencodeConfig(
                        OpencodeConfig.Mode.DIRECT,
                        URI.create("http://example.invalid"),
                        "secret",
                        root);
        try (var service = new OpencodeService(config)) {
            assertThrows(
                    IllegalArgumentException.class,
                    () ->
                            service.create(
                                    new OpencodeService.CreateRequest(
                                            "demo", null, "retry", null)));
            assertThat(service.list()).isEmpty();
        }
    }
}
