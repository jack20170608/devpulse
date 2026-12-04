package io.github.devpulse.cli;

import io.github.devpulse.bash.DaemonManager;
import io.github.devpulse.execution.RunHistory;
import io.github.devpulse.server.json.Json;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Spec;

@Command(
        name = "daemon",
        mixinStandardHelpOptions = true,
        description = "Inspect and stop workflow daemons.",
        subcommands = {DaemonCommand.ListDaemons.class, StopCommand.class})
public final class DaemonCommand implements Runnable {
    @Spec private CommandSpec spec;

    @Override
    public void run() {
        spec.commandLine().usage(spec.commandLine().getOut());
    }

    @Command(name = "list", mixinStandardHelpOptions = true, description = "List run daemons.")
    static final class ListDaemons extends StatusCommand.Selected {
        @Option(
                names = "--run",
                paramLabel = "RUN_ID",
                required = true,
                description = "Select a run by ID.")
        private String id;

        ListDaemons() {}

        ListDaemons(Integer port) {
            super(port);
        }

        @Override
        String runId() {
            return id;
        }

        @Override
        String commandName() {
            return "daemon list";
        }

        @Override
        int display(ServerHistory remote, RunHistory.Observation item, boolean json)
                throws IOException, InterruptedException {
            var snapshot = item.snapshot();
            var daemons = remote.daemons(snapshot.id());
            var out = spec.commandLine().getOut();
            if (json) {
                var byName = new LinkedHashMap<String, List<DaemonManager.Instance>>();
                for (var task : snapshot.tasks()) {
                    if (daemons.containsKey(task.id())) {
                        byName.put(task.name(), daemons.get(task.id()));
                    }
                }
                out.println(Json.toJson(new Daemons(snapshot.id(), byName)));
            } else if (daemons.isEmpty()) {
                out.println("No daemon processes recorded in this run.");
            } else {
                StatusCommand.printDaemons(spec, snapshot, daemons);
            }
            out.flush();
            return ExitCodes.OK;
        }
    }

    record Daemons(String runId, Map<String, List<DaemonManager.Instance>> tasks) {}
}
