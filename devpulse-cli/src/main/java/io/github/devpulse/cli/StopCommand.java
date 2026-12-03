package io.github.devpulse.cli;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

@Command(
        name = "stop",
        mixinStandardHelpOptions = true,
        versionProvider = VersionProvider.class,
        description = "Stop recorded local daemon processes.")
public final class StopCommand implements Callable<Integer> {
    @Spec private CommandSpec spec;

    @Parameters(
            index = "0",
            arity = "0..1",
            paramLabel = "TASK",
            description =
                    "Daemon whose recorded instances to stop; defaults to all daemons "
                            + "in the selected run, in reverse dependency order.")
    private String task;

    @Option(
            names = "--directory",
            defaultValue = ".",
            description = "Workspace directory (default: ${DEFAULT-VALUE}).")
    private Path directory;

    @Option(
            names = "--run",
            paramLabel = "ID",
            description = "Select a recorded run instead of the latest.")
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
            var history = new ServerHistory(directory, null);
            String runId;
            if (run == null) {
                var latest = history.latest();
                if (latest.isEmpty()) {
                    out.println("No pulse executions recorded.");
                    return 0;
                }
                runId = latest.get().snapshot().id();
            } else {
                runId = history.get(run).snapshot().id();
            }
            var result = history.stop(runId, task, instance);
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
            err.println("stop: " + exception.getMessage());
            return 1;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            err.println("stop: interrupted.");
            return 130;
        }
    }
}
