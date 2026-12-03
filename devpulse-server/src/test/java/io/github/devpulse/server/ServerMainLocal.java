package io.github.devpulse.server;

/** IDE entry point for running the local server from the test classpath. */
public final class ServerMainLocal {
    private ServerMainLocal() {}

    public static void main(String[] args) {
        var options = new String[args.length + 1];
        options[0] = "--no-browser-auth";
        System.arraycopy(args, 0, options, 1, args.length);
        ServerMain.main(options);
    }
}
