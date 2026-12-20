package io.github.devpulse.bash;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Runs exactly one resolved script. The caller owns the task log and output file. */
public final class BashExecutor {
    public static final String OUTPUT_VARIABLE = "DEVPULSE_OUTPUT";
    private static final int CAPTURE_LIMIT = 64 * 1024;

    /** The process could not be started; unlike I/O failures this is a task failure. */
    public static final class StartFailure extends IOException {
        public StartFailure(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private final BashShell bash;
    private final PrintWriter console;
    private final Object cleanupGate = new Object();

    public BashExecutor(BashShell bash, PrintWriter console) {
        this.bash = bash;
        this.console = console;
    }

    public record Request(
            String name,
            String script,
            Path directory,
            Map<String, String> environment,
            Duration timeout,
            Path outputFile,
            List<String> outputs,
            List<String> argv,
            boolean noLog) {
        public Request(
                String name,
                String script,
                Path directory,
                Map<String, String> environment,
                Duration timeout,
                Path outputFile,
                List<String> outputs) {
            this(
                    name,
                    script,
                    directory,
                    environment,
                    timeout,
                    outputFile,
                    outputs,
                    List.of(),
                    false);
        }

        public Request {
            argv = argv == null ? List.of() : List.copyOf(argv);
            if ((script == null || script.isBlank()) && argv.isEmpty())
                throw new IllegalArgumentException("Command or Bash script must not be blank.");
            environment = Map.copyOf(environment);
            outputs = List.copyOf(outputs);
        }
    }

    public BashResult execute(Request request, TaskLog log)
            throws IOException, InterruptedException, TimeoutException, TaskOutputs.Invalid {
        return execute(request, log, false);
    }

    /**
     * Discard outputs only when nonzero exits are known to be failures before policy evaluation.
     */
    public BashResult execute(Request request, TaskLog log, boolean discardFailedOutputs)
            throws IOException, InterruptedException, TimeoutException, TaskOutputs.Invalid {
        ProcessBuilder builder;
        if (request.argv().isEmpty()) {
            builder = bash.script(request.directory());
            builder.environment().putAll(request.environment());
        } else {
            builder = new ProcessBuilder(request.argv());
            builder.directory(request.directory().toFile());
            builder.environment().putAll(request.environment());
            builder.environment().remove("BASH_ENV");
            builder.environment().remove("ENV");
            builder.environment().keySet().removeIf(name -> name.startsWith("BASH_FUNC_"));
        }
        builder.environment()
                .put(
                        OUTPUT_VARIABLE,
                        request.outputFile().toAbsolutePath().toString().replace('\\', '/'));
        Files.write(request.outputFile(), new byte[0]);
        if (Thread.interrupted()) throw new InterruptedException();
        event(request.name(), log, "Started.");
        Process process;
        try {
            process = builder.start();
        } catch (IOException failure) {
            var target = request.argv().isEmpty() ? "Bash" : request.argv().getFirst();
            throw new StartFailure(
                    target + " could not be started: " + failure.getMessage(), failure);
        }
        var io = Executors.newVirtualThreadPerTaskExecutor();
        try {
            var stdout = io.submit(() -> drain(request, log, process, process.getInputStream()));
            var stderr = io.submit(() -> drain(request, log, process, process.getErrorStream()));
            var input =
                    io.submit(() -> {
                        try (var stream = process.getOutputStream()) {
                            if (request.argv().isEmpty()) {
                                stream.write(
                                        request.script()
                                                .replace("\r\n", "\n")
                                                .getBytes(StandardCharsets.UTF_8));
                                stream.write('\n');
                            }
                        }
                        return null;
                    });
            if (request.timeout() != null
                    && !process.waitFor(request.timeout().toNanos(), TimeUnit.NANOSECONDS)) {
                throw new TimeoutException("Bash exceeded " + request.timeout());
            }
            int rc = process.waitFor();
            var out = stdout.get();
            var err = stderr.get();
            try {
                input.get();
            } catch (ExecutionException failure) {
                // An early exit may close stdin before all script bytes are written.
                if (!(failure.getCause() instanceof IOException)) throw failure;
            }
            event(request.name(), log, "Finished with exit code " + rc + ".");
            Map<String, String> outputs =
                    discardFailedOutputs && rc != 0
                            ? Map.of()
                            : TaskOutputs.read(request.outputFile(), request.outputs());
            return new BashResult(
                    rc, outputs, out.text(), err.text(), out.truncated, err.truncated);
        } catch (ExecutionException failure) {
            if (failure.getCause() instanceof IOException error) throw error;
            if (failure.getCause() instanceof Error error) throw error;
            throw new IOException("Bash I/O failed.", failure.getCause());
        } finally {
            try {
                synchronized (cleanupGate) {
                    ProcessTree.terminate(process.toHandle(), bash, request.directory());
                }
            } finally {
                io.shutdownNow();
                io.close();
            }
        }
    }

    private void event(String name, TaskLog log, String message) throws IOException {
        log.event("INFO", message);
        console.println("[" + name + "] " + message);
        console.flush();
    }

    private Capture drain(Request request, TaskLog log, Process process, InputStream stream)
            throws IOException, InterruptedException {
        var capture = new Capture();
        try (stream;
                var line = new ByteArrayOutputStream()) {
            var buffer = new byte[8192];
            boolean cr = false;
            while (true) {
                if (Thread.interrupted()) throw new InterruptedException();
                int available = stream.available();
                if (available == 0) {
                    // Descendants can retain a pipe long after Bash has exited.
                    if (!process.isAlive() && stream.available() == 0) break;
                    Thread.sleep(10);
                    continue;
                }
                int count = stream.read(buffer, 0, Math.min(available, buffer.length));
                if (count < 0) break;
                capture.append(buffer, count);
                for (int i = 0; i < count; i++) {
                    byte b = buffer[i];
                    if (b == '\n' && cr) {
                        cr = false;
                        continue;
                    }
                    cr = b == '\r';
                    if (cr || b == '\n') {
                        flush(request, log, line, true);
                    } else {
                        if (line.size() >= CAPTURE_LIMIT && (b & 0xc0) != 0x80) {
                            flush(request, log, line, false);
                        }
                        line.write(b);
                    }
                }
            }
            if (line.size() > 0) flush(request, log, line, true);
            return capture;
        } catch (IOException failure) {
            // Do not leave the process blocked on a pipe if its log writer fails.
            synchronized (cleanupGate) {
                ProcessTree.terminate(process.toHandle(), bash, request.directory());
            }
            throw failure;
        }
    }

    private void flush(Request request, TaskLog log, ByteArrayOutputStream bytes, boolean newline)
            throws IOException {
        var line = bytes.toString(StandardCharsets.UTF_8);
        bytes.reset();
        if (request.noLog()) return;
        synchronized (log) {
            var transcript = log.transcript();
            transcript.write(line);
            if (newline) transcript.write('\n');
            transcript.flush();
            console.println("[" + request.name() + "] " + line);
            console.flush();
        }
    }

    private static final class Capture {
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        private boolean truncated;

        void append(byte[] buffer, int count) {
            int length = Math.min(count, CAPTURE_LIMIT - bytes.size());
            bytes.write(buffer, 0, length);
            truncated |= count > length;
        }

        String text() {
            if (!truncated) return bytes.toString(StandardCharsets.UTF_8);
            var decoder =
                    StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPLACE);
            var chars = CharBuffer.allocate(bytes.size());
            // endOfInput=false leaves a partial UTF-8 sequence at the cutoff undecoded.
            decoder.decode(ByteBuffer.wrap(bytes.toByteArray()), chars, false);
            return chars.flip().toString();
        }
    }
}
