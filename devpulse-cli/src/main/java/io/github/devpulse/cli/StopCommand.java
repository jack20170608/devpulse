package io.github.devpulse.cli;

import java.io.IOException;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Spec;

@Command(
        name = "stop",
        mixinStandardHelpOptions = true,
        versionProvider = VersionProvider.class,
        description = "Stop recorded local daemon processes.")
public final class StopCommand implements Callable<Integer> {
    private final Integer serverPort;

    public StopCommand() {
        this(null);
    }

    StopCommand(Integer serverPort) {
        this.serverPort = serverPort;
    }

    @Spec private CommandSpec spec;

    @Option(
            names = "--task",
            paramLabel = "TASK",
            description =
                    "Daemon whose recorded instances to stop; defaults to all daemons "
                            + "in the selected run, in reverse dependency order.")
    private String task;

    @Option(
            names = "--run",
            paramLabel = "RUN_ID",
            required = true,
            description = "Select a recorded run.")
    private String run;

    @Option(
            names = "--instance",
            paramLabel = "ID",
            description = "Stop one instance of TASK instead of all its instances.")
    private String instance;

    @Override
    public Integer call() {
        var out = spec.commandLine().getOut();
        var err = spec.commandLine().getErr();
        try {
            if (instance != null && task == null) {
                throw new IOException("--instance requires a task name.");
            }
            var result = new ServerHistory(null, serverPort).stop(run, task, instance);
            if (result.stopped().isEmpty() && result.failures().isEmpty()) {
                out.println("No daemon processes recorded in this run.");
                return 0;
            }
            for (var name : result.stopped()) {
                out.println(
                        "["
                                + name
                                + "] "
                                + (instance == null ? "All instances" : "Instance " + instance)
                                + " stopped (or already exited).");
            }
            for (var failure : result.failures()) {
                for (var message : failure.message().split("\\n")) {
                    err.println("[" + failure.task() + "] " + message);
                }
            }
            return result.failures().isEmpty() ? 0 : 1;
        } catch (IOException exception) {
            err.println("daemon stop: " + exception.getMessage());
            return 1;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            err.println("daemon stop: interrupted.");
            return ExitCodes.INTERRUPTED;
        }
    }
}
