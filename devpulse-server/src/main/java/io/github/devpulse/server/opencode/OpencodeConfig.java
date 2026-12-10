package io.github.devpulse.server.opencode;

import java.net.URI;
import java.nio.file.Path;
import java.util.Locale;

/** Environment-backed opencode transport configuration. */
public record OpencodeConfig(Mode mode, URI url, String password, Path bridgeRoot) {
    public enum Mode {
        DIRECT,
        BRIDGE
    }

    public static OpencodeConfig fromEnvironment() {
        String rawMode = env("DEVPULSE_OPENCODE_MODE", "direct");
        Mode mode;
        try {
            mode = Mode.valueOf(rawMode.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException(
                    "DEVPULSE_OPENCODE_MODE must be direct or bridge, not " + rawMode);
        }
        URI url = URI.create(env("DEVPULSE_OPENCODE_URL", "http://127.0.0.1:4096"));
        String password = env("DEVPULSE_OPENCODE_PASSWORD", null);
        Path root =
                Path.of(
                                env(
                                        "DEVPULSE_OPENCODE_BRIDGE_ROOT",
                                        Path.of(
                                                        System.getProperty("user.home"),
                                                        ".devpulse",
                                                        "opencode-bridge")
                                                .toString()))
                        .toAbsolutePath()
                        .normalize();
        return new OpencodeConfig(mode, url, password, root);
    }

    private static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }
}
