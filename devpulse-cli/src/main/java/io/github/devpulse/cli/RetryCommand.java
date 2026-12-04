package io.github.devpulse.cli;

import java.io.IOException;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

@Command(
        name = "retry",
        mixinStandardHelpOptions = true,
        versionProvider = VersionProvider.class,
        description = "Retry a recorded run on the server.")
public final class RetryCommand implements Callable<Integer> {
    private final Integer serverPort;

    public RetryCommand() {
        this(null);
    }

    RetryCommand(Integer serverPort) {
        this.serverPort = serverPort;
    }

    @Spec private CommandSpec spec;

    @Parameters(index = "0", paramLabel = "RUN_ID", description = "Run to retry.")
    private String runId;

    @Option(names = "--jobs", paramLabel = "N", description = "Concurrency limit for the retry.")
    private Integer jobs;

    @Option(
            names = "--dry-run",
            description = "Report the rerun and reuse sets without executing anything.")
    private boolean dryRun;

    @Option(names = "--from-scratch", description = "Ignore every reuse and rerun all nodes.")
    private boolean fromScratch;

    @Option(
            names = "--format",
            paramLabel = "FORMAT",
            defaultValue = "text",
            description = "Result format: text (default) or json.")
    private OutputFormat format;

    @Override
    public Integer call() {
        var out = spec.commandLine().getOut();
        var err = spec.commandLine().getErr();
        var json = format == OutputFormat.json;
        if (jobs != null && jobs <= 0) {
            return CommandOutput.fail(
                    json,
                    out,
                    err,
                    "run retry",
                    ExitCodes.USAGE,
                    "USAGE",
                    "--jobs must be a positive integer.",
                    null);
        }
        try {
            var history = new ServerHistory(null, serverPort);
            if (!dryRun) {
                var id = history.retry(runId, fromScratch, jobs);
                out.println(json ? ServerHistory.runIdJson(id) : "Run ID: " + id);
                out.flush();
                return ExitCodes.OK;
            }
            var plan = history.retryPlan(runId, fromScratch, jobs);
            if (json) {
                out.println(
                        PulseJson.retry(runId, true, plan.rerun(), plan.reuse(), plan.reasons()));
            } else {
                out.println(
                        "Retry plan for "
                                + runId
                                + " ("
                                + plan.rerun().size()
                                + " to rerun, "
                                + plan.reuse().size()
                                + " to reuse)");
                if (!plan.rerun().isEmpty()) {
                    out.println("Rerun:");
                    plan.rerun()
                            .forEach(name ->
                                    out.println("  [" + name + "] " + plan.reasons().get(name)));
                }
                if (!plan.reuse().isEmpty()) {
                    out.println("Reuse:");
                    plan.reuse().forEach(name -> out.println("  [" + name + "]"));
                    err.println(
                            "run retry: reused nodes keep their parent results; changes to "
                                    + "working-tree files are not detected. Use --from-scratch to "
                                    + "rerun everything.");
                }
            }
            out.flush();
            return ExitCodes.OK;
        } catch (InterruptedException exception) {
            return CommandOutput.interrupted(json, out, err, "run retry", "interrupted.");
        } catch (IOException exception) {
            return RunStartCommand.remoteFailure(
                    json, out, err, ServerHistory.errorCode(exception), exception.getMessage());
        }
    }
}
