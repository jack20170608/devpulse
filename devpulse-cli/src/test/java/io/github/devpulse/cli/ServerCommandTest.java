package io.github.devpulse.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.PrintWriter;
import java.io.StringWriter;
import org.junit.jupiter.api.Test;
import picocli.CommandLine;

class ServerCommandTest {
    @Test
    void startAndRunExposeTheBrowserAuthenticationOption() {
        var output = new StringWriter();
        var command = new CommandLine(new ServerCommand());
        command.setOut(new PrintWriter(output, true));

        assertThat(command.execute("start", "--help")).isZero();
        assertThat(output.toString())
                .contains(
                        "--no-browser-auth",
                        "--host",
                        "--max-jobs",
                        "--log-level",
                        "--database",
                        "--runs",
                        "--opencode-mode",
                        "--opencode-url",
                        "--opencode-password",
                        "--opencode-bridge-root");

        output.getBuffer().setLength(0);
        assertThat(command.execute("run", "--help")).isZero();
        assertThat(output.toString()).contains("--no-browser-auth", "--host", "--opencode-mode");
    }
}
