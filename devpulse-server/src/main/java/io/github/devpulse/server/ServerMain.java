package io.github.devpulse.server;

import io.github.devpulse.server.config.AppConfig;
import io.github.devpulse.server.config.ServerPaths;
import io.github.devpulse.server.config.ServerSettings;
import io.github.devpulse.server.logging.Logging;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;

/**
 * The server's process entry point, independent of the CLI's command tree.
 *
 * <p>{@code devpulse server start} spawns this class; a service manager can invoke it directly with
 * {@code java -cp devpulse.jar io.github.devpulse.server.ServerMain --config ...}. It is not a
 * second user-facing command: the product still ships one binary and one command name.
 */
public final class ServerMain {
    private ServerMain() {}

    public static void main(String[] args) {
        System.exit(run(args));
    }

    /** Parse the daemon arguments and run until shutdown. Visible for tests. */
    static int run(String[] args) {
        Path configFile = null;
        Integer port = null;
        Path directory = null;
        boolean noBrowserAuth = false;
        for (var i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--config" -> {
                    if (++i >= args.length) {
                        return usage("--config needs a value");
                    }
                    configFile = Path.of(args[i]);
                }
                case "--port" -> {
                    if (++i >= args.length) {
                        return usage("--port needs a value");
                    }
                    try {
                        port = Integer.parseInt(args[i]);
                    } catch (NumberFormatException exception) {
                        return usage("--port must be an integer");
                    }
                }
                case "--directory" -> {
                    if (++i >= args.length) {
                        return usage("--directory needs a value");
                    }
                    directory = Path.of(args[i]);
                }
                case "--no-browser-auth" -> noBrowserAuth = true;
                case "--help", "-h" -> {
                    usage(System.out);
                    return 0;
                }
                default -> {
                    System.err.println("devpulse-server: unknown argument: " + args[i]);
                    usage(System.err);
                    return 2;
                }
            }
        }
        AppConfig config;
        try {
            config = AppConfig.load(configFile, port, directory);
        } catch (IllegalArgumentException exception) {
            System.err.println("devpulse-server: " + exception.getMessage());
            return 2;
        }
        return serve(config, noBrowserAuth);
    }

    /**
     * Open the context and run the server in the foreground until the process is interrupted.
     *
     * <p>Shared with {@code devpulse server run}, so both entry points have one lifecycle.
     */
    public static int serve(AppConfig config) {
        return serve(config, false);
    }

    /** Run with the selected browser authentication policy. */
    public static int serve(AppConfig config, boolean noBrowserAuth) {
        Logging.configure(config.logLevel());
        ServerContext context;
        try {
            context = ServerContext.open(settings(config));
        } catch (IOException exception) {
            System.err.println(
                    "devpulse-server: cannot open the server context: " + exception.getMessage());
            return 1;
        }
        ServerBootstrap.Running running;
        try {
            running = ServerBootstrap.start(context, noBrowserAuth);
        } catch (IOException | RuntimeException exception) {
            System.err.println(
                    "devpulse-server: cannot start the server: " + exception.getMessage());
            return 1;
        }
        var latch = new CountDownLatch(1);
        var shutdown =
                Thread.ofPlatform()
                        .unstarted(() -> {
                            running.close();
                            latch.countDown();
                        });
        Runtime.getRuntime().addShutdownHook(shutdown);
        System.out.println(
                "devpulse-server listening on http://127.0.0.1:"
                        + running.port()
                        + " (boot "
                        + running.bootId()
                        + ")");
        if (noBrowserAuth) {
            System.out.println(
                    "WARNING: Browser authentication is disabled; any local process can access"
                            + " the server API.");
            System.out.println("Dashboard: http://127.0.0.1:" + running.port() + "/");
        } else {
            System.out.println("Open " + running.tokenUrl() + " to authenticate this browser.");
        }
        System.out.flush();
        try {
            latch.await();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
        return 0;
    }

    private static ServerSettings settings(AppConfig config) {
        var paths = ServerPaths.defaults();
        return new ServerSettings(
                config.host(),
                config.port(),
                paths.state(),
                config.runDirectory().toAbsolutePath(),
                paths.database());
    }

    private static int usage(String message) {
        System.err.println("devpulse-server: " + message);
        usage(System.err);
        return 2;
    }

    private static void usage(PrintStream out) {
        out.println(
                "Usage: devpulse-server [--config <path>] [--port <n>] [--directory <path>]"
                        + " [--no-browser-auth]");
        out.println("Normally started by 'devpulse server start' or a service manager.");
    }
}
