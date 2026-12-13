package io.github.devpulse.server;

import io.github.devpulse.server.config.AppConfig;
import io.github.devpulse.server.logging.Logging;
import java.io.IOException;
import java.io.PrintStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The server's process entry point, independent of the CLI's command tree.
 *
 * <p>{@code devpulse server start} spawns this class; a service manager can invoke it directly with
 * {@code java -cp devpulse.jar io.github.devpulse.server.ServerMain -c ...}. All settings except
 * the configuration file live in {@code server.conf}; this entry point only selects the file.
 */
public final class ServerMain {
    private ServerMain() {}

    private static final Logger logger = LoggerFactory.getLogger(ServerMain.class);

    public static void main(String[] args) {
        System.exit(run(args));
    }

    /** Parse the daemon arguments and run until shutdown. Visible for tests. */
    static int run(String[] args) {
        ServerArguments parsed;
        try {
            parsed = ServerArguments.parse(args);
        } catch (ServerArguments.UsageException exception) {
            logger.error("devpulse-server: " + exception.getMessage());
            usage(System.err);
            return 2;
        }
        if (parsed.help()) {
            usage(System.out);
            return 0;
        }

        AppConfig config;
        try {
            config =
                    parsed.configFile() == null
                            ? AppConfig.load(null, AppConfig.Overrides.none())
                            : AppConfig.loadExplicit(
                                    parsed.configFile(), AppConfig.Overrides.none());
        } catch (IllegalArgumentException exception) {
            logger.error("devpulse-server: " + exception.getMessage());
            return 2;
        }
        return serve(config);
    }

    /**
     * Open the context and run the server in the foreground until the process is interrupted.
     *
     * <p>Shared with {@code devpulse server run}, so both entry points have one lifecycle.
     */
    public static int serve(AppConfig config) {
        Logging.configure(config.logLevel());
        System.out.println(config.dump());
        var noBrowserAuth = !config.web().browserAuth();
        ServerContext context;
        try {
            context = ServerContext.open(config);
        } catch (IOException | RuntimeException exception) {
            logger.error(
                    "devpulse-server: cannot open the server context: " + exception.getMessage());
            return 1;
        }
        ServerBootstrap.Running running;
        try {
            running = ServerBootstrap.start(context);
        } catch (IOException | RuntimeException exception) {
            logger.error("devpulse-server: cannot start the server: " + exception.getMessage());
            return 1;
        }
        var shutdown =
                Thread.ofPlatform()
                        .unstarted(() -> {
                            running.close();
                            context.signalShutdown();
                        });
        Runtime.getRuntime().addShutdownHook(shutdown);
        System.out.println(
                "devpulse-server listening on http://"
                        + config.host()
                        + ":"
                        + running.port()
                        + " (boot "
                        + running.bootId()
                        + ")");
        if (noBrowserAuth) {
            System.out.println(
                    "WARNING: Browser authentication is disabled; any local process can access"
                            + " the server API.");
            System.out.println("Dashboard: http://" + config.host() + ":" + running.port() + "/");
        } else {
            System.out.println("Open " + running.tokenUrl() + " to authenticate this browser.");
        }
        System.out.flush();
        try {
            context.awaitShutdown();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        } finally {
            running.close();
            try {
                Runtime.getRuntime().removeShutdownHook(shutdown);
            } catch (IllegalStateException ignored) {
                // The JVM is already running shutdown hooks.
            }
        }
        return 0;
    }

    private static void usage(PrintStream out) {
        out.print(ServerArguments.usage());
        out.flush();
    }
}
