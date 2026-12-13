package io.github.devpulse.server;

import java.nio.file.Path;

/** Parsed daemon arguments. All settings except the configuration file live in server.conf. */
record ServerArguments(Path configFile, boolean help) {

    static ServerArguments parse(String[] args) {
        Path configFile = null;
        for (var i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--config", "-c" -> {
                    if (++i >= args.length) {
                        throw new UsageException("--config needs a value");
                    }
                    configFile = Path.of(args[i]);
                }
                case "--help", "-h" -> {
                    return new ServerArguments(null, true);
                }
                default -> throw new UsageException("unknown argument: " + args[i]);
            }
        }
        return new ServerArguments(configFile, false);
    }

    static String usage() {
        return """
        Usage: devpulse-server [-c|--config <path>]
        All server settings are read from server.conf; -c selects one explicit file.
        Normally started by 'devpulse server start' or a service manager.
        """;
    }

    static final class UsageException extends RuntimeException {
        UsageException(String message) {
            super(message);
        }
    }
}
