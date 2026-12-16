package io.github.devpulse.bash;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Runs one non-interactive Bash script with separate stdout/stderr capture and an optional
 * timeout. Unlike the legacy adapter this never merges stderr into stdout and always returns a
 * result object instead of throwing for a non-zero exit code.
 */
public final class BashProcessExecutor {
    private static final int MAX_STDOUT_BYTES = 1024 * 1024;
    private static final int MAX_STDERR_BYTES = 256 * 1024;

    public record Execution(int exitCode, String stdout, String stderr, boolean timedOut) {}

    private BashProcessExecutor() {}

    public static Execution run(
            BashShell bash,
            Path directory,
            String script,
            Map<String, String> environment,
            Duration timeout)
            throws IOException, InterruptedException {
        return run(bash, directory, script, environment, timeout, line -> {}, line -> {});
    }

    /**
     * Runs one script and streams every complete stdout/stderr line to the callbacks while still
     * returning the bounded captured output in the result.
     */
    public static Execution run(
            BashShell bash,
            Path directory,
            String script,
            Map<String, String> environment,
            Duration timeout,
            Consumer<String> stdoutLines,
            Consumer<String> stderrLines)
            throws IOException, InterruptedException {
        Objects.requireNonNull(bash, "bash");
        Objects.requireNonNull(directory, "directory");
        Objects.requireNonNull(script, "script");
        Objects.requireNonNull(environment, "environment");
        Objects.requireNonNull(stdoutLines, "stdoutLines");
        Objects.requireNonNull(stderrLines, "stderrLines");
        var build =
                bash.script(directory.toAbsolutePath().normalize())
                        .redirectInput(ProcessBuilder.Redirect.PIPE);
        build.environment().putAll(environment);
        var process = build.start();
        var timedOut = false;
        var io = Executors.newVirtualThreadPerTaskExecutor();
        try {
            var stdout =
                    io.submit(
                            () ->
                                    readLimited(
                                            process,
                                            process.getInputStream(),
                                            MAX_STDOUT_BYTES,
                                            stdoutLines));
            var stderr =
                    io.submit(
                            () ->
                                    readLimited(
                                            process,
                                            process.getErrorStream(),
                                            MAX_STDERR_BYTES,
                                            stderrLines));
            var input =
                    io.submit(() -> {
                        try (var stream = process.getOutputStream()) {
                            stream.write(script.replace("\r\n", "\n").getBytes(StandardCharsets.UTF_8));
                            stream.write('\n');
                        } catch (IOException ignored) {
                            // An early exit can close stdin before the whole script is written.
                        }
                        return null;
                    });
            if (timeout == null) {
                process.waitFor();
            } else if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                timedOut = true;
                ProcessTree.terminate(process.toHandle(), bash, directory);
            }
            var out = stdout.get();
            var err = stderr.get();
            try {
                input.get();
            } catch (ExecutionException ignored) {
                // The process may have exited before consuming stdin.
            }
            var code = timedOut ? 124 : process.exitValue();
            return new Execution(code, out, err, timedOut);
        } catch (InterruptedException exception) {
            terminate(process, bash, directory);
            throw exception;
        } catch (ExecutionException exception) {
            terminate(process, bash, directory);
            var cause = exception.getCause();
            if (cause instanceof IOException ioException) {
                throw ioException;
            }
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw new IOException(cause);
        } finally {
            terminate(process, bash, directory);
            io.shutdownNow();
            io.close();
        }
    }

    private static String readLimited(
            Process process, InputStream stream, int limit, Consumer<String> lines)
            throws IOException, InterruptedException {
        var output = new ByteArrayOutputStream();
        var pending = new ByteArrayOutputStream();
        var buffer = new byte[8192];
        var total = 0;
        var truncated = false;
        try (stream) {
            while (true) {
                if (Thread.interrupted()) {
                    throw new InterruptedException("Output reader interrupted.");
                }
                var available = stream.available();
                if (available == 0) {
                    if (!process.isAlive()) {
                        if (stream.available() == 0) {
                            break;
                        }
                        continue;
                    }
                    Thread.sleep(10);
                    continue;
                }
                var read = stream.read(buffer, 0, Math.min(available, buffer.length));
                if (read < 0) {
                    break;
                }
                if (total < limit) {
                    var write = Math.min(read, limit - total);
                    output.write(buffer, 0, write);
                    total += write;
                    if (write < read) {
                        truncated = true;
                    }
                } else {
                    truncated = true;
                }
                for (var index = 0; index < read; index++) {
                    var b = buffer[index];
                    if (b == (byte) '\n') {
                        var line = pending.toString(StandardCharsets.UTF_8);
                        if (line.endsWith("\r")) {
                            line = line.substring(0, line.length() - 1);
                        }
                        lines.accept(line);
                        pending.reset();
                    } else {
                        pending.write(b);
                    }
                }
            }
        }
        if (pending.size() > 0) {
            lines.accept(pending.toString(StandardCharsets.UTF_8));
        }
        var text = output.toString(StandardCharsets.UTF_8);
        return truncated ? text + "\n... [Output truncated]" : text;
    }

    private static void terminate(Process process, BashShell bash, Path directory) {
        try {
            if (process.isAlive()) {
                ProcessTree.terminate(process.toHandle(), bash, directory);
            }
        } catch (IOException ignored) {
            process.destroyForcibly();
        }
    }
}
