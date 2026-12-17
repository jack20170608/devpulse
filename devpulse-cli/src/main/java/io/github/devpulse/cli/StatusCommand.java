package io.github.devpulse.cli;

import io.github.devpulse.bash.DaemonManager;
import io.github.devpulse.execution.RunHistory;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.ParameterException;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

abstract class StatusCommand implements Callable<Integer> {
    private final Integer serverPort;

    StatusCommand() {
        this(null);
    }

    StatusCommand(Integer serverPort) {
        this.serverPort = serverPort;
    }

    @Spec CommandSpec spec;

    @Option(
            names = "--format",
            paramLabel = "FORMAT",
            defaultValue = "text",
            description = "Result format: text (default) or json.")
    private OutputFormat format;

    @Override
    public final Integer call() {
        var out = spec.commandLine().getOut();
        var err = spec.commandLine().getErr();
        var json = format == OutputFormat.json;
        validate();
        try {
            return display(server(), json);
        } catch (IOException exception) {
            var code = ServerHistory.errorCode(exception);
            return CommandOutput.fail(
                    json,
                    out,
                    err,
                    commandName(),
                    "TARGET_INVALID".equals(code)
                            ? ExitCodes.TARGET_INVALID
                            : ExitCodes.INFRASTRUCTURE,
                    code,
                    exception.getMessage(),
                    exception);
        } catch (InterruptedException exception) {
            return CommandOutput.interrupted(json, out, err, commandName(), "interrupted.");
        }
    }

    String commandName() {
        return "run " + spec.name();
    }

    void validate() {}

    Path workspace() {
        return null;
    }

    private ServerHistory server() throws IOException {
        return new ServerHistory(workspace(), serverPort);
    }

    abstract int display(ServerHistory remote, boolean json)
            throws IOException, InterruptedException;

    int noRuns(boolean json) {
        var out = spec.commandLine().getOut();
        if (json) {
            out.println(StatusJson.list(List.of(), Instant.now()));
            out.flush();
        } else {
            out.println("No workflow runs recorded.");
        }
        return ExitCodes.OK;
    }

    @Command(name = "list", mixinStandardHelpOptions = true, description = "List recorded runs.")
    static final class ListRuns extends StatusCommand {
        @Option(names = "--workspace", description = "Filter by workspace directory.")
        private Path workspace;

        ListRuns() {}

        ListRuns(Integer port) {
            super(port);
        }

        @Override
        Path workspace() {
            return workspace;
        }

        @Override
        int display(ServerHistory remote, boolean json) throws IOException, InterruptedException {
            var records = remote.list();
            if (records.isEmpty()) {
                return noRuns(json);
            }
            var now = Instant.now();
            var out = spec.commandLine().getOut();
            if (json) {
                out.println(StatusJson.list(records, now));
                out.flush();
                return ExitCodes.OK;
            }
            out.printf(
                    "%-36s %-12s %-20s %-20s %-20s %s%n",
                    "RUN_ID", "STATE", "TARGET", "STARTED", "FINISHED", "DURATION");
            for (var item : records) {
                var snapshot = item.snapshot();
                out.printf(
                        "%-36s %-12s %-20s %-20s %-20s %s%n",
                        snapshot.id(),
                        snapshot.state(),
                        snapshot.target(),
                        time(snapshot.startedAt()),
                        time(snapshot.finishedAt()),
                        duration(
                                snapshot.startedAt(),
                                snapshot.finishedAt(),
                                snapshot.state(),
                                now));
                if (item.warning() != null) {
                    spec.commandLine().getErr().println(snapshot.id() + ": " + item.warning());
                }
            }
            if (records.stream().anyMatch(item -> estimated(item.snapshot().state()))) {
                timingNote(spec);
            }
            return ExitCodes.OK;
        }
    }

    abstract static class Selected extends StatusCommand {
        Selected() {}

        Selected(Integer port) {
            super(port);
        }

        abstract String runId();

        @Override
        final int display(ServerHistory remote, boolean json)
                throws IOException, InterruptedException {
            var item = remote.get(runId());
            if (item.warning() != null && !json) {
                spec.commandLine().getErr().println(item.warning());
            }
            return display(remote, item, json);
        }

        abstract int display(ServerHistory remote, RunHistory.Observation item, boolean json)
                throws IOException, InterruptedException;
    }

    @Command(name = "logs", mixinStandardHelpOptions = true, description = "Print a task log.")
    static final class Logs extends Selected {
        @Parameters(index = "0", paramLabel = "RUN_ID", description = "Select a run by ID.")
        private String id;

        @Option(
                names = "--task",
                paramLabel = "TASK",
                required = true,
                description = "Task to read.")
        private String log;

        @Option(
                names = "--tail",
                paramLabel = "N",
                description = "Keep the last N lines; 0 keeps all (JSON defaults to 200).")
        private Integer tail;

        @Option(
                names = "--grep",
                paramLabel = "REGEX",
                description = "Keep matching lines (use (?i) for case-insensitive matching).")
        private String grep;

        private Pattern filter;

        Logs() {}

        Logs(Integer port) {
            super(port);
        }

        @Override
        String runId() {
            return id;
        }

        @Override
        void validate() {
            if (tail != null && tail < 0) {
                throw new ParameterException(spec.commandLine(), "--tail must not be negative.");
            }
            try {
                filter = grep == null ? null : Pattern.compile(grep);
            } catch (PatternSyntaxException exception) {
                throw new ParameterException(
                        spec.commandLine(),
                        "Invalid --grep regular expression: " + exception.getDescription());
            }
        }

        @Override
        int display(ServerHistory remote, RunHistory.Observation item, boolean json)
                throws IOException, InterruptedException {
            var out = spec.commandLine().getOut();
            var snapshot = item.snapshot();
            var task =
                    snapshot.tasks().stream()
                            .filter(value -> value.name().equals(log))
                            .findFirst()
                            .orElse(null);
            if (task == null) {
                return CommandOutput.fail(
                        json,
                        out,
                        spec.commandLine().getErr(),
                        commandName(),
                        ExitCodes.TARGET_INVALID,
                        "TARGET_INVALID",
                        "Task not found in this run: " + log,
                        null);
            }
            var path = task.logPath();
            var input = remote.log(snapshot.id(), log);
            if (input == null) {
                var note = "No log was created for " + log + " (state: " + task.state() + ").";
                if (json) {
                    out.println(
                            StatusJson.log(
                                    log, task.state().name(), path, List.of(), 0, 0, false, note));
                    out.flush();
                } else {
                    out.println(note);
                }
                return ExitCodes.OK;
            }
            var limit = tail == null ? (json ? 200 : 0) : tail;
            LogTail.Result result;
            try (var reader =
                    new java.io.BufferedReader(
                            new java.io.InputStreamReader(
                                    input, java.nio.charset.StandardCharsets.UTF_8))) {
                result = LogTail.read(reader, limit, filter);
            }
            if (json) {
                out.println(
                        StatusJson.log(
                                log,
                                task.state().name(),
                                path,
                                result.lines(),
                                result.matched(),
                                result.total(),
                                result.truncated(),
                                null));
                out.flush();
                return ExitCodes.OK;
            }
            result.lines().forEach(out::println);
            if (result.truncated()) {
                spec.commandLine()
                        .getErr()
                        .println(
                                "run logs: showing the last "
                                        + result.lines().size()
                                        + " of "
                                        + result.matched()
                                        + " matching lines; raise --tail or pass --tail 0 for all.");
            }
            return ExitCodes.OK;
        }
    }

    @Command(name = "show", mixinStandardHelpOptions = true, description = "Show a recorded run.")
    static final class Show extends Selected {
        @Parameters(index = "0", paramLabel = "RUN_ID")
        private String id;

        Show() {}

        Show(Integer port) {
            super(port);
        }

        @Override
        String runId() {
            return id;
        }

        @Override
        int display(ServerHistory remote, RunHistory.Observation item, boolean json)
                throws IOException, InterruptedException {
            var out = spec.commandLine().getOut();
            var snapshot = item.snapshot();
            var daemons = remote.daemons(snapshot.id());
            var now = Instant.now();
            if (json) {
                out.println(StatusJson.run(snapshot, daemons, item.warning(), now));
                out.flush();
                return ExitCodes.OK;
            }
            out.println("Run ID: " + snapshot.id());
            out.println("Target: " + snapshot.target());
            out.println("State: " + snapshot.state());
            out.println("Started: " + time(snapshot.startedAt()));
            out.println("Finished: " + time(snapshot.finishedAt()));
            out.println(
                    "Duration: "
                            + duration(
                                    snapshot.startedAt(),
                                    snapshot.finishedAt(),
                                    snapshot.state(),
                                    now));
            out.println("Parallelism: " + snapshot.parallelism());
            out.printf(
                    "%-24s %-12s %-5s %-20s %-20s %s%n",
                    "TASK", "STATE", "EXIT", "STARTED", "FINISHED", "DURATION");
            for (var task : snapshot.tasks()) {
                out.printf(
                        "%-24s %-12s %-5s %-20s %-20s %s%n",
                        task.name(),
                        task.state(),
                        task.exitCode() == null ? "-" : task.exitCode(),
                        time(task.startedAt()),
                        time(task.startedAt() == null ? null : task.finishedAt()),
                        duration(task.startedAt(), task.finishedAt(), task.state(), now));
                if (task.action() != null) {
                    out.println(
                            "  "
                                    + task.displayName()
                                    + " / "
                                    + task.action()
                                    + " · "
                                    + (task.outcome() == null ? task.state() : task.outcome()));
                    if (task.skipped()) out.println("  Skipped: " + task.skipReason());
                    if (task.result() != null)
                        for (var entry : task.result().results()) {
                            out.println(
                                    "  Item "
                                            + entry.item()
                                            + ": "
                                            + entry.outcome()
                                            + " (attempts: "
                                            + entry.attempts()
                                            + ")");
                        }
                }
                if (task.error() != null) {
                    out.println("  " + task.error());
                }
                if (task.action() != null || task.attempts() > 1) {
                    out.println("  Attempts: " + task.attempts());
                }
                task.outputs()
                        .forEach((key, value) -> out.println("  Output " + key + "=" + value));
                if (task.daemonHealth() != null) {
                    out.println(
                            "  Recorded daemon health: "
                                    + task.daemonHealth()
                                    + "; observed: "
                                    + time(task.daemonCheckedAt()));
                    if (task.daemonError() != null) {
                        out.println("  " + task.daemonError());
                    }
                }
            }
            printDaemons(spec, snapshot, daemons);
            if (estimated(snapshot.state())
                    || snapshot.tasks().stream().anyMatch(task -> estimated(task.state()))) {
                timingNote(spec);
            }
            return ExitCodes.OK;
        }
    }

    static void printDaemons(
            CommandSpec spec,
            RunHistory.Snapshot snapshot,
            Map<String, List<DaemonManager.Instance>> daemons) {
        if (daemons.isEmpty()) {
            return;
        }
        var out = spec.commandLine().getOut();
        out.println();
        out.println("Daemon processes (live checks; run state records the pipeline outcome):");
        out.printf("%-24s %-36s %-7s %-12s %s%n", "TASK", "INSTANCE", "ATTEMPT", "STATE", "PID");
        for (var task : snapshot.tasks()) {
            for (var instance : daemons.getOrDefault(task.id(), List.of())) {
                var observation = instance.observation();
                out.printf(
                        "%-24s %-36s %-7s %-12s %s%n",
                        task.name(),
                        instance.id(),
                        instance.attempt(),
                        observation.state(),
                        observation.pid());
                if (observation.detail() != null) {
                    out.println("  " + observation.detail());
                }
            }
        }
    }

    private static String time(Instant value) {
        return value == null ? "-" : value.truncatedTo(ChronoUnit.SECONDS).toString();
    }

    private static String duration(
            Instant start, Instant finish, RunHistory.State state, Instant now) {
        if (start == null || (finish == null && state != RunHistory.State.RUNNING)) {
            return "-";
        }
        var elapsed = Duration.between(start, finish == null ? now : finish);
        if (elapsed.isNegative()) {
            return "-";
        }
        String value;
        if (elapsed.getSeconds() == 0) {
            value = elapsed.toMillis() + "ms";
        } else {
            var amount = elapsed.getSeconds() + elapsed.getNano() / 1e9;
            var unit = "s";
            if (elapsed.getSeconds() >= 3600) {
                amount /= 3600;
                unit = "h";
            } else if (elapsed.getSeconds() >= 60) {
                amount /= 60;
                unit = "m";
            }
            value = String.format(Locale.ROOT, "%.2f", amount).replaceAll("\\.?0+$", "") + unit;
        }
        return (estimated(state) ? "~" : "") + value + (finish == null ? " (running)" : "");
    }

    private static boolean estimated(RunHistory.State state) {
        return state == RunHistory.State.INTERRUPTED || state == RunHistory.State.CANCELLED;
    }

    private static void timingNote(CommandSpec spec) {
        spec.commandLine()
                .getOut()
                .println(
                        "~ marks estimated timing; finish may be cancellation "
                                + "or recovery time, not the actual process exit.");
    }
}
