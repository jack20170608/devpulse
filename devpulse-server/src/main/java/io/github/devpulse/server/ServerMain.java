package io.github.devpulse.server;

import io.github.devpulse.server.config.AppConfig;
import io.github.devpulse.server.config.ServerSettings;
import io.github.devpulse.server.logging.Logging;
import java.io.IOException;
import java.io.PrintStream;
import java.net.URI;
import java.nio.file.Path;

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
        String host = null;
        Integer port = null;
        Path directory = null;
        Path bash = null;
        Integer maxJobs = null;
        String logLevel = null;
        Path database = null;
        Path runs = null;
        String opencodeMode = null;
        URI opencodeUrl = null;
        String opencodePassword = null;
        Path bridgeRoot = null;
        boolean noBrowserAuth = false;
        for (var i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--config" -> {
                    if (++i >= args.length) {
                        return usage("--config needs a value");
                    }
                    configFile = Path.of(args[i]);
                }
                case "--host" -> {
                    if (++i >= args.length) {
                        return usage("--host needs a value");
                    }
                    host = args[i];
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
                case "--run-bash" -> {
                    if (++i >= args.length) {
                        return usage("--run-bash needs a value");
                    }
                    bash = Path.of(args[i]);
                }
                case "--max-jobs" -> {
                    if (++i >= args.length) {
                        return usage("--max-jobs needs a value");
                    }
                    try {
                        maxJobs = Integer.parseInt(args[i]);
                    } catch (NumberFormatException exception) {
                        return usage("--max-jobs must be an integer");
                    }
                }
                case "--log-level" -> {
                    if (++i >= args.length) {
                        return usage("--log-level needs a value");
                    }
                    logLevel = args[i];
                }
                case "--database" -> {
                    if (++i >= args.length) {
                        return usage("--database needs a value");
                    }
                    database = Path.of(args[i]);
                }
                case "--runs" -> {
                    if (++i >= args.length) {
                        return usage("--runs needs a value");
                    }
                    runs = Path.of(args[i]);
                }
                case "--opencode-mode" -> {
                    if (++i >= args.length) {
                        return usage("--opencode-mode needs a value");
                    }
                    opencodeMode = args[i];
                }
                case "--opencode-url" -> {
                    if (++i >= args.length) {
                        return usage("--opencode-url needs a value");
                    }
                    try {
                        opencodeUrl = URI.create(args[i]);
                    } catch (IllegalArgumentException exception) {
                        return usage("--opencode-url must be a URI");
                    }
                }
                case "--opencode-password" -> {
                    if (++i >= args.length) {
                        return usage("--opencode-password needs a value");
                    }
                    opencodePassword = args[i];
                }
                case "--opencode-bridge-root" -> {
                    if (++i >= args.length) {
                        return usage("--opencode-bridge-root needs a value");
                    }
                    bridgeRoot = Path.of(args[i]);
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
        var overrides =
                new AppConfig.Overrides(
                        host,
                        port,
                        directory,
                        bash,
                        maxJobs,
                        logLevel,
                        database,
                        runs,
                        opencodeMode,
                        opencodeUrl,
                        opencodePassword,
                        bridgeRoot);
        AppConfig config;
        try {
            config = AppConfig.load(configFile, overrides);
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
            context = ServerContext.open(ServerSettings.from(config));
        } catch (IOException | RuntimeException exception) {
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
        var shutdown =
                Thread.ofPlatform()
                        .unstarted(() -> {
                            running.close();
                            context.signalShutdown();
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

    private static int usage(String message) {
        System.err.println("devpulse-server: " + message);
        usage(System.err);
        return 2;
    }

    private static void usage(PrintStream out) {
        out.println(
                "Usage: devpulse-server [--config <path>] [--host <host>] [--port <n>]"
                        + " [--directory <path>] [--run-bash <path>] [--max-jobs <n>]"
                        + " [--log-level <level>] [--database <path>] [--runs <path>]"
                        + " [--opencode-mode direct|bridge] [--opencode-url <uri>]"
                        + " [--opencode-password <value>] [--opencode-bridge-root <path>]"
                        + " [--no-browser-auth]");
        out.println("Normally started by 'devpulse server start' or a service manager.");
    }
}
