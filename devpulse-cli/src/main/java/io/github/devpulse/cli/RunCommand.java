package io.github.devpulse.cli;

import java.io.IOException;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

@Command(
        name = "run",
        mixinStandardHelpOptions = true,
        versionProvider = VersionProvider.class,
        description = "Start, inspect, and manage workflow runs.",
        subcommands = {
            RunStartCommand.class,
            StatusCommand.ListRuns.class,
            StatusCommand.Show.class,
            StatusCommand.Logs.class,
            RunCommand.Cancel.class,
            RetryCommand.class
        })
public final class RunCommand implements Runnable {
    @Spec private CommandSpec spec;

    @Override
    public void run() {
        spec.commandLine().usage(spec.commandLine().getOut());
    }

    @Command(name = "cancel", mixinStandardHelpOptions = true, description = "Cancel a run.")
    static final class Cancel implements Callable<Integer> {
        private final Integer serverPort;

        Cancel() {
            this(null);
        }

        Cancel(Integer serverPort) {
            this.serverPort = serverPort;
        }

        @Spec private CommandSpec spec;

        @Parameters(paramLabel = "RUN_ID")
        private String id;

        @Override
        public Integer call() {
            var out = spec.commandLine().getOut();
            var err = spec.commandLine().getErr();
            try {
                new ServerHistory(null, serverPort).cancel(id);
                out.println("Cancellation requested for run " + id + ".");
                return ExitCodes.OK;
            } catch (InterruptedException exception) {
                return CommandOutput.interrupted(false, out, err, "run cancel", "interrupted.");
            } catch (IOException exception) {
                return RunStartCommand.remoteFailure(
                        false,
                        out,
                        err,
                        ServerHistory.errorCode(exception),
                        exception.getMessage());
            }
        }
    }
}
