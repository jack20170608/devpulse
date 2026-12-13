package io.github.devpulse.server;

/** IDE entry point for running the local server from the test classpath. */
public final class ServerMainLocal {
    private ServerMainLocal() {}

    public static void main(String[] args) {
        ServerMain.main(args);
    }
}
