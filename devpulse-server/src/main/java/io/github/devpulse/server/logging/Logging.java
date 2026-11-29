package io.github.devpulse.server.logging;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.encoder.PatternLayoutEncoder;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.ConsoleAppender;
import java.util.Locale;
import org.slf4j.LoggerFactory;

/**
 * Installs the console appender from configuration instead of {@code logback.xml}.
 *
 * <p>One format fewer to package, and no Joran/XML reflection at startup. The configured level
 * applies to the {@code io.github.devpulse} loggers; third-party libraries stay at WARN so a debug
 * session does not become a Netty/Hikari flood.
 */
public final class Logging {
    private static final String PRODUCT_LOGGER = "io.github.devpulse";
    private static final String PATTERN =
            "%d{HH:mm:ss.SSS} %-5level [%thread] %logger{36} - %msg%n";
    private static final String[] QUIET_LOGGERS = {
        "io.muserver", "io.netty", "com.zaxxer.hikari", "org.jdbi", "org.h2"
    };

    private Logging() {}

    /** Configure the process once, before the server opens its context. */
    public static void configure(String level) {
        if (!(LoggerFactory.getILoggerFactory() instanceof LoggerContext context)) {
            return;
        }
        context.reset();
        var encoder = new PatternLayoutEncoder();
        encoder.setContext(context);
        encoder.setPattern(PATTERN);
        encoder.start();
        var console = new ConsoleAppender<ILoggingEvent>();
        console.setContext(context);
        console.setEncoder(encoder);
        console.start();

        var root = context.getLogger(Logger.ROOT_LOGGER_NAME);
        root.setLevel(Level.WARN);
        root.addAppender(console);
        context.getLogger(PRODUCT_LOGGER).setLevel(level(level));
        for (var name : QUIET_LOGGERS) {
            context.getLogger(name).setLevel(Level.WARN);
        }
    }

    /** Map the configuration value to a logback level. Visible for tests. */
    static Level level(String value) {
        if (value == null) {
            throw new IllegalArgumentException("log level must not be null");
        }
        return switch (value.toLowerCase(Locale.ROOT)) {
            case "trace" -> Level.TRACE;
            case "debug" -> Level.DEBUG;
            case "info" -> Level.INFO;
            case "warn" -> Level.WARN;
            case "error" -> Level.ERROR;
            default -> throw new IllegalArgumentException("Unknown log level: " + value);
        };
    }
}
