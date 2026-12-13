package io.github.devpulse.server.config;

/** HTTP listener configuration. */
public record WebConfig(String host, int port, boolean browserAuth) {
    public static final int DEFAULT_PORT = 18080;

    public WebConfig {
        if (!"127.0.0.1".equals(host) && !"localhost".equals(host)) {
            throw new IllegalArgumentException("server.host must be loopback, not " + host);
        }
        if (port < 0 || port > 65535) {
            throw new IllegalArgumentException("server.port must be between 0 and 65535");
        }
    }

    public WebConfig(String host, int port) {
        this(host, port, true);
    }

    public static WebConfig defaults() {
        return new WebConfig("127.0.0.1", DEFAULT_PORT, true);
    }
}
