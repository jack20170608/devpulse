package io.github.devpulse.server.opencode;

import java.net.URI;
import java.nio.file.Path;

/** Runtime configuration for the optional opencode transport. */
public record OpencodeConfig(Mode mode, URI url, String password, Path bridgeRoot) {
    public enum Mode {
        DIRECT,
        BRIDGE
    }

    public OpencodeConfig {
        if (mode == null || url == null || bridgeRoot == null) {
            throw new IllegalArgumentException("opencode mode, url and bridge root are required");
        }
    }

    /** Defaults used by embedded tests and by a settings object without an app config. */
    public static OpencodeConfig defaults() {
        return new OpencodeConfig(
                Mode.DIRECT,
                URI.create("http://127.0.0.1:4096"),
                null,
                Path.of(System.getProperty("user.home"), ".devpulse", "opencode-bridge"));
    }
}
