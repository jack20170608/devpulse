package io.github.devpulse.cli;

import com.typesafe.config.ConfigException;
import io.github.devpulse.execution.PulseConfiguration;
import io.github.devpulse.execution.PulsePlan;
import io.github.devpulse.execution.RunHistory;
import io.github.devpulse.execution.WorkflowRun;
import io.github.devpulse.review.TaskDetails;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

@Command(
        name = "run",
        mixinStandardHelpOptions = true,
        versionProvider = VersionProvider.class,
        subcommands = {
            DoctorCommand.class,
            InitCommand.class,
            ReviewCommand.class,
            StatusCommand.class,
            StopCommand.class,
            RetryCommand.class
        },
        description = "Run a local task or pipeline " + "according to its dependencies.")
public final class RunCommand implements Callable<Integer> {
    /** Default concurrency until the application configuration exposes it. */
    private static final int DEFAULT_PARALLELISM = 4;

    private final Integer serverPort;

    public RunCommand() {
        this(null);
    }

    RunCommand(Integer serverPort) {
        this.serverPort = serverPort;
    }

    @Spec private CommandSpec spec;

    @Parameters(
            index = "0",
            arity = "0..1",
            defaultValue = "dev",
            paramLabel = "WORKFLOW",
            description = "Task or pipeline to run " + "(default: ${DEFAULT-VALUE}).")
    private String workflow;

    @Option(
            names = "--directory",
            defaultValue = ".",
            description = "Workspace directory for execution (default: ${DEFAULT-VALUE}).")
    private Path directory;

    @Option(
            names = "--bash",
            paramLabel = "PATH",
            description = "Explicit path to Bash (Git Bash on Windows).")
    private Path bash;

    @Option(
            names = "--jobs",
            paramLabel = "N",
            description = "Maximum concurrent tasks; overrides parallelism.")
    private Integer jobs;

    @Option(names = "--dry-run", description = "Validate and print the plan without running tasks.")
    private boolean dryRun;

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

        Path workflowFile;
        PulseConfiguration config;
        try {
            workflowFile = WorkflowFiles.resolve(directory, Path.of(".workflow"), workflow);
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

        var concurrency = jobs == null ? DEFAULT_PARALLELISM : jobs;
        if (dryRun) {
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

        return runRemote(config, workflowFile, concurrency, json, out, err);
    }

    private int runRemote(
            PulseConfiguration config,
            Path workflowFile,
            int concurrency,
            boolean json,
            PrintWriter out,
            PrintWriter err) {
        String submission = null;
        ServerHistory server = null;
        Thread hook = null;
        var finished = new AtomicBoolean();
        try {
            if (!json) {
                out.println(
                        "Workflow: "
                                + workflowFile
                                + " ("
                                + WorkflowFiles.source(config.directory(), workflowFile)
                                + ")");
                out.flush();
            }
            server = new ServerHistory(config.directory(), serverPort);
            submission = server.reserve(workflowFile, concurrency, bash);
            var client = server;
            var submissionId = submission;
            hook =
                    Thread.ofPlatform()
                            .unstarted(() -> {
                                if (!finished.get()) {
                                    cancel(client, submissionId, err);
                                }
                            });
            Runtime.getRuntime().addShutdownHook(hook);
            server.start(submission);
            var deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
            String id;
            while (true) {
                var status = server.submission(submission);
                if ("STARTED".equals(status.state()) && status.runId() != null) {
                    id = status.runId();
                    break;
                }
                if ("FAILED".equals(status.state())) {
                    finished.set(true);
                    return remoteFailure(json, out, err, status.errorCode(), status.errorMessage());
                }
                if ("CANCELLED".equals(status.state())) {
                    finished.set(true);
                    return interrupted(json, out, err);
                }
                if (System.nanoTime() >= deadline) {
                    throw new IOException("Timed out waiting for run startup.");
                }
                Thread.sleep(100);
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
            finished.set(true);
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
            Thread.interrupted();
            if (server != null && submission != null && !finished.get()) {
                cancel(server, submission, err);
                finished.set(true);
            }
            Thread.currentThread().interrupt();
            return interrupted(json, out, err);
        } catch (IOException exception) {
            if (server != null && submission != null && !finished.get()) {
                cancel(server, submission, err);
                finished.set(true);
            }
            return fail(
                    json,
                    out,
                    err,
                    ExitCodes.INFRASTRUCTURE,
                    "INFRASTRUCTURE",
                    exception.getMessage(),
                    exception);
        } finally {
            if (hook != null) {
                finished.set(true);
                try {
                    Runtime.getRuntime().removeShutdownHook(hook);
                } catch (IllegalStateException exception) {
                    // Shutdown is already in progress.
                }
            }
        }
    }

    private static void cancel(ServerHistory server, String id, PrintWriter err) {
        try {
            server.cancelSubmission(id);
        } catch (IOException exception) {
            err.println(
                    "devpulse: could not cancel submission " + id + ": " + exception.getMessage());
            err.flush();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            err.println("devpulse: cancellation of submission " + id + " was interrupted.");
            err.flush();
        }
    }

    private static int remoteFailure(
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
