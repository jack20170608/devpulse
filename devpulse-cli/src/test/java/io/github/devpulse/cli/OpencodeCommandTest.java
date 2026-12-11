package io.github.devpulse.cli;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import picocli.CommandLine;

class OpencodeCommandTest {
    @Test
    void sandboxDoesNotAcceptPasswordOnCommandLine() {
        var command = new CommandLine(new OpencodeCommand.Sandbox());
        var failure =
                assertThrows(
                        CommandLine.UnmatchedArgumentException.class,
                        () ->
                                command.parseArgs(
                                        "--root", "bridge", "--channel", "example", "--password"));
        assertThat(failure).hasMessageContaining("--password");
    }
}
