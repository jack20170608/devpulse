package io.github.devpulse.cli;

import com.typesafe.config.ConfigException;
import io.github.devpulse.execution.PulseConfiguration;
import io.github.devpulse.execution.PulsePlan;
import io.github.devpulse.execution.RunHistory;
import io.github.devpulse.execution.WorkflowRun;
import io.github.devpulse.review.TaskDetails;
import io.github.devpulse.server.config.ServerSettings;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

@Command(
        name = "start",
        mixinStandardHelpOptions = true,
        versionProvider = VersionProvider.class,
        description = "Start a workflow on the server and follow its execution.")
public final class RunStartCommand implements Callable<Integer> {
    private final Integer serverPort;

    public RunStartCommand() {
        this(null);
    }

    RunStartCommand(Integer serverPort) {
        this.serverPort = serverPort;
    }

    @Spec private CommandSpec spec;

    @Parameters(index = "0", paramLabel = "WORKFLOW", description = "Workflow name or file path.")
    private String workflow;

    @Option(
            names = "--workspace",
            defaultValue = ".",
            description = "Select the workspace (default: ${DEFAULT-VALUE}).")
    private Path directory;

    @Option(
            names = "--source",
            defaultValue = "auto",
            description = "Workflow source: ${COMPLETION-CANDIDATES}.")
    private WorkflowFiles.Source source;

    @Option(
            names = "--jobs",
            paramLabel = "N",
            description = "Maximum concurrent tasks; overrides parallelism.")
    private Integer jobs;

    @Option(
            names = "--dry-run",
            description = "Preview the execution plan without submitting a run.")
    private boolean dryRun;

    @Option(names = "--detach", description = "Print the run ID without following execution.")
    private boolean detach;

    @Option(
            names = "--format",
            paramLabel = "FORMAT",
            defaultValue = "text",
            description =
                    "Result format: text (default) or json. "
                            + "JSON prints exactly one document on stdout; "
                            + "task logs then go only to their log files.")
    private OutputFormat format;

    @Override
    public Integer call() {
        var out = spec.commandLine().getOut();
        var err = spec.commandLine().getErr();
        var json = format == OutputFormat.json;

        if (jobs != null && jobs <= 0) {
            return fail(
                    json,
                    out,
                    err,
                    ExitCodes.USAGE,
                    "USAGE",
                    "--jobs must be a positive integer.",
                    null);
        }

        if (detach && dryRun) {
            return fail(
                    json,
                    out,
                    err,
                    ExitCodes.USAGE,
                    "USAGE",
                    "--detach cannot be combined with --dry-run.",
                    null);
        }

        Path workflowFile;
        PulseConfiguration config;
        try {
            workflowFile = WorkflowFiles.resolve(directory, source, workflow);
            config = PulseConfiguration.load(directory, workflowFile);
        } catch (ConfigException | IOException exception) {
            return fail(
                    json,
                    out,
                    err,
                    ExitCodes.CONFIG_INVALID,
                    "CONFIG_INVALID",
                    exception.getMessage(),
                    exception);
        }

        PulsePlan plan;
        try {
            plan = config.plan();
        } catch (ConfigException.BadValue exception) {
            return fail(
                    json,
                    out,
                    err,
                    ExitCodes.CONFIG_GRAPH,
                    "CONFIG_GRAPH",
                    exception.getMessage(),
                    exception);
        } catch (IOException exception) {
            return fail(
                    json,
                    out,
                    err,
                    ExitCodes.TARGET_INVALID,
                    "TARGET_INVALID",
                    exception.getMessage(),
                    exception);
        }

        if (dryRun) {
            var concurrency = jobs == null ? ServerSettings.DEFAULT_JOBS : jobs;
            if (json) {
                out.println(
                        PulseJson.plan(
                                config.workflowId(),
                                config.directory(),
                                workflowFile,
                                WorkflowFiles.source(config.directory(), workflowFile),
                                concurrency,
                                plan));
            } else {
                out.println(
                        "Plan: "
                                + config.workflowId()
                                + " ("
                                + plan.tasks().size()
                                + " tasks, parallelism "
                                + concurrency
                                + ")");
                out.println(
                        "Workflow: "
                                + workflowFile
                                + " ("
                                + WorkflowFiles.source(config.directory(), workflowFile)
                                + ")");
                for (var task : plan.tasks()) {
                    out.println("[" + task.name() + "] needs: " + task.needs());
                    out.println(task.command());
                    TaskDetails.daemonDetails(task, plan.daemonOptions().get(task.name()))
                            .forEach(out::println);
                }
            }
            out.flush();
            return ExitCodes.OK;
        }

        return runRemote(config, workflowFile, json, out, err);
    }

    private int runRemote(
            PulseConfiguration config,
            Path workflowFile,
            boolean json,
            PrintWriter out,
            PrintWriter err) {
        try {
            if (!json && !detach) {
                out.println(
                        "Workflow: "
                                + workflowFile
                                + " ("
                                + WorkflowFiles.source(config.directory(), workflowFile)
                                + ")");
                out.flush();
            }
            var server = new ServerHistory(config.directory(), serverPort);
            var id = server.submit(workflowFile, jobs);
            if (detach) {
                out.println(json ? ServerHistory.runIdJson(id) : id);
                out.flush();
                return ExitCodes.OK;
            }
            if (!json) {
                out.println("Run ID: " + id);
                out.flush();
            }
            long offset = 0;
            io.github.devpulse.server.api.RunResource.Completion completion;
            while (true) {
                if (!json) {
                    var chunk = server.console(id, offset);
                    out.print(chunk.text());
                    out.flush();
                    offset = chunk.nextOffset();
                }
                var result = server.completion(id);
                if (result.isPresent()) {
                    completion = result.get();
                    if (!json) {
                        while (true) {
                            var chunk = server.console(id, offset);
                            out.print(chunk.text());
                            if (chunk.nextOffset() == offset) {
                                break;
                            }
                            offset = chunk.nextOffset();
                        }
                    }
                    break;
                }
                Thread.sleep(100);
            }
            if (completion.errorCode() != null) {
                return remoteFailure(
                        json, out, err, completion.errorCode(), completion.errorMessage());
            }
            var result = completion.result();
            if (result == null) {
                throw new IOException("Server returned no run result.");
            }
            var ok = result.state() == RunHistory.State.SUCCESS;
            if (json) {
                out.println(
                        PulseJson.run(
                                config.workflowId(),
                                config.directory(),
                                workflowFile,
                                WorkflowFiles.source(config.directory(), workflowFile),
                                id,
                                result.state().name(),
                                result.succeeded(),
                                result.failed(),
                                result.skipped(),
                                result.daemons().name(),
                                ok));
            } else {
                out.println(
                        "[pulse] Finished: "
                                + result.succeeded()
                                + " succeeded, "
                                + result.failed()
                                + " failed, "
                                + result.skipped()
                                + " skipped.");
            }
            out.flush();
            return exitCodeFor(result);
        } catch (InterruptedException exception) {
            return interrupted(json, out, err);
        } catch (ServerHistory.RequestFailure exception) {
            return remoteFailure(json, out, err, exception.code(), exception.getMessage());
        } catch (IOException exception) {
            return fail(
                    json,
                    out,
                    err,
                    ExitCodes.INFRASTRUCTURE,
                    "INFRASTRUCTURE",
                    exception.getMessage(),
                    exception);
        }
    }

    static int remoteFailure(
            boolean json, PrintWriter out, PrintWriter err, String code, String message) {
        if ("INTERRUPTED".equals(code)) {
            return interrupted(json, out, err);
        }
        var actualCode = code == null ? "INFRASTRUCTURE" : code;
        var exitCode =
                switch (actualCode) {
                    case "USAGE" -> ExitCodes.USAGE;
                    case "CONFIG_INVALID" -> ExitCodes.CONFIG_INVALID;
                    case "CONFIG_GRAPH" -> ExitCodes.CONFIG_GRAPH;
                    case "TARGET_INVALID" -> ExitCodes.TARGET_INVALID;
                    case "ENVIRONMENT" -> ExitCodes.ENVIRONMENT;
                    case "RETRY_REFUSED" -> ExitCodes.RETRY_REFUSED;
                    default -> ExitCodes.INFRASTRUCTURE;
                };
        return fail(json, out, err, exitCode, actualCode, message, null);
    }

    /**
     * Map a run to the exit code that names what to fix. A daemon problem outranks an ordinary task
     * failure, because the daemon is the precondition for everything that depends on it.
     */
    static int exitCodeFor(WorkflowRun.Result result) {
        if (result.state() == RunHistory.State.SUCCESS) {
            return ExitCodes.OK;
        }
        return switch (result.daemons()) {
            case NEVER_READY -> ExitCodes.DAEMON_NOT_READY;
            case LOST -> ExitCodes.DAEMON_LOST;
            case NONE -> ExitCodes.TASK_FAILED;
        };
    }

    private static Integer interrupted(boolean json, PrintWriter out, PrintWriter err) {
        return CommandOutput.interrupted(json, out, err, "devpulse", "execution interrupted.");
    }

    /**
     * Report a classified failure. JSON mode writes one error document to stdout; text mode keeps
     * the previous single-line message on stderr. The returned code is the process exit code.
     */
    private static Integer fail(
            boolean json,
            PrintWriter out,
            PrintWriter err,
            int exitCode,
            String code,
            String message,
            Exception cause) {
        return CommandOutput.fail(json, out, err, "devpulse", exitCode, code, message, cause);
    }
}
