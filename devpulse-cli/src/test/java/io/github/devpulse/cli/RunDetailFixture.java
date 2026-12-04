package io.github.devpulse.cli;

import io.github.devpulse.core.dag.DagDaemon;
import io.github.devpulse.core.dag.DagGraph;
import io.github.devpulse.core.dag.TaskKey;
import io.github.devpulse.execution.PlanManifest;
import io.github.devpulse.execution.RunHistory;
import io.github.devpulse.storage.RunStore;
import io.github.devpulse.storage.model.DaemonRecord;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;

final class RunDetailFixture {
    private RunDetailFixture() {}

    static String recordRun(Path directory, RunStore store) throws IOException {
        var graph = DagGraph.builder();
        var build = TaskKey.of("build", Integer.class);
        var server = TaskKey.of("server", ProcessHandle.class);
        graph.node(build, List.<TaskKey<?>>of());
        graph.node(server, List.<TaskKey<?>>of());
        var nodes = new LinkedHashMap<String, PlanManifest.Node>();
        nodes.put("build", new PlanManifest.Node("build", "fp-build", List.of()));
        nodes.put("server", new PlanManifest.Node("server", "fp-server", List.of()));
        var manifest =
                new PlanManifest("dev", directory.toString(), 2, "bash", "test", null, nodes);
        try (var writer =
                new RunHistory(directory, directory.resolve("runs"), store)
                        .begin("dev", graph.build(), 2, manifest)) {
            writer.started("build");
            try (var log = writer.openLog("build")) {
                log.transcript().write("build finished\n");
            }
            writer.completed("build", RunHistory.State.SUCCESS, 0, null, Instant.now());
            writer.started("server");
            var serverTask =
                    writer.snapshot().tasks().stream()
                            .filter(task -> task.name().equals("server"))
                            .findFirst()
                            .orElseThrow();
            writer.store()
                    .recordDaemon(
                            new DaemonRecord(
                                    writer.id(),
                                    serverTask.id(),
                                    "instance-1",
                                    1,
                                    "server",
                                    "bash",
                                    4242L,
                                    Instant.now(),
                                    "true",
                                    null,
                                    1_000_000_000L,
                                    100_000_000L,
                                    1_000_000_000L,
                                    100_000_000L,
                                    null,
                                    null,
                                    null,
                                    Instant.now(),
                                    null,
                                    null));
            writer.completed("server", RunHistory.State.READY, null, null, Instant.now());
            writer.daemonChecked("server", DagDaemon.Health.READY, null, Instant.now());
            writer.ended(RunHistory.State.SUCCESS);
            return writer.id();
        }
    }
}
