package io.github.devpulse.server;

import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/** Console output is attached after the run directory is created. */
final class RunConsole extends Writer {
    private Writer output;

    synchronized void open(Path path) throws IOException {
        output =
                Files.newBufferedWriter(
                        path, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
    }

    @Override
    public synchronized void write(char[] chars, int offset, int length) throws IOException {
        if (output == null) {
            throw new IOException("Run console is not open.");
        }
        output.write(chars, offset, length);
    }

    @Override
    public synchronized void flush() throws IOException {
        if (output != null) {
            output.flush();
        }
    }

    @Override
    public synchronized void close() throws IOException {
        if (output != null) {
            output.close();
        }
    }
}
