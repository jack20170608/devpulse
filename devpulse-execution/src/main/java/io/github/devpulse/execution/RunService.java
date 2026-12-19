package io.github.devpulse.execution;

import io.github.devpulse.bash.BashShell;
import io.github.devpulse.bash.TaskHistory;
import io.github.devpulse.core.dag.DagRun;
import io.github.devpulse.core.dag.DagWorkflow;
import io.github.devpulse.execution.workflow.TaskAction;
import io.github.devpulse.execution.workflow.TaskResult;
import io.github.devpulse.execution.workflow.TaskRuntime;
import io.github.devpulse.execution.workflow.WorkflowPlan;
import io.github.devpulse.storage.RunStore;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Executes one planned run and records it.
 *
 * <p>This is the piece the CLI and a local server must share. Planning and error classification
 * stay with the caller (they decide what an invalid configuration means for the user), and
 * presentation stays there too. Everything in between — adapter binding, run history, the
 * cancellation hook, and the reuse index — lives here, so a second front end does not have to copy
 * it.
 */
public final class RunService {

    /** A finished run: the id it was recorded under, and the result the caller classifies. */
    public record Outcome(String runId, WorkflowRun.Result result) {}

    public record Reuse(String parentRunId, Map<String, TaskResult> results) {
        public static final Reuse NONE = new Reuse(null, Map.of());

        public Reuse {
            results = Map.copyOf(results);
            if (!results.isEmpty()) {
                Objects.requireNonNull(parentRunId, "parentRunId");
            }
        }
    }

    private RunService() {}

    /** Bind a fresh runtime for each run, never for the lifetime of a reusable plan. */
    public static DagRun newRun(
            WorkflowPlan plan,
            BashShell bash,
            Path directory,
            PrintWriter console,
            TaskHistory history,
            int jobs,
            DagRun.Listener listener) {
        var registers = plan.newRegisters();
        var runtime = new TaskRuntime(registers, bash, directory, console, history);
        return bind(plan, runtime, Reuse.NONE).newRun(jobs, listener);
    }

    private static DagWorkflow bind(WorkflowPlan plan, TaskRuntime runtime, Reuse reuse) {
        var workflow = DagWorkflow.builder(plan.graph());
        for (var task : plan.tasks()) {
            var key = WorkflowPlan.key(task.id());
            if (task.action() instanceof TaskAction.Daemon daemon) {
                workflow.daemon(key, runtime.daemon(task, daemon), daemon.options());
            } else if (reuse.results().containsKey(task.id())) {
                workflow.task(
                        key,
                        context -> {
                            context.checkCancelled();
                            return runtime.reuse(task.id(), reuse.results().get(task.id()));
                        });
            } else {
                workflow.task(key, context -> runtime.execute(task, context));
            }
        }
        return workflow.build();
    }

    /**
     * Run the plan to completion.
     *
     * @param shell the validated Bash to execute with; discovery stays with the caller so a missing
     *     Bash keeps its own classification
     * @param console where task output goes; pass a writer over a null stream to keep it silent
     * @param onStarted receives the run id once the record exists, before the first task starts
     */
    public static Outcome execute(
            BashShell shell,
            Path directory,
            String target,
            PlanManifest.WorkflowRef workflow,
            WorkflowPlan plan,
            int concurrency,
            PrintWriter console,
            Consumer<String> onStarted,
            Path runs,
            RunStore store,
            Reuse reuse)
            throws IOException, InterruptedException {
        Objects.requireNonNull(shell, "shell");
        Objects.requireNonNull(directory, "directory");
        Objects.requireNonNull(plan, "plan");
        Objects.requireNonNull(console, "console");
        Objects.requireNonNull(onStarted, "onStarted");
        Objects.requireNonNull(store, "store");
        Objects.requireNonNull(reuse, "reuse");

        var fingerprints = plan.fingerprints();
        try (var history =
                new RunHistory(directory, runs, store)
                        .begin(
                                target,
                                plan.graph(),
                                concurrency,
                                manifest(
                                        target,
                                        directory,
                                        workflow,
                                        plan,
                                        concurrency,
                                        shell,
                                        fingerprints,
                                        reuse.parentRunId()),
                                reuse.results().keySet())) {
            try {
                onStarted.accept(history.id());
            } catch (RuntimeException | Error failure) {
                try {
                    history.ended(RunHistory.State.FAILED);
                } catch (IOException exception) {
                    failure.addSuppressed(exception);
                }
                throw failure;
            }
            var runtime = new TaskRuntime(plan.newRegisters(), shell, directory, console, history);
            var run = new WorkflowRun(bind(plan, runtime, reuse), history, concurrency, runtime);
            var hook = Thread.ofPlatform().unstarted(run::cancel);
            Runtime.getRuntime().addShutdownHook(hook);
            try {
                var result = run.execute();
                var executed = new LinkedHashMap<>(fingerprints);
                executed.keySet().removeAll(reuse.results().keySet());
                recordReuse(history, executed);
                return new Outcome(history.id(), result);
            } finally {
                try {
                    Runtime.getRuntime().removeShutdownHook(hook);
                } catch (IllegalStateException exception) {
                    // Shutdown is already in progress; the hook owns cancellation.
                }
            }
        }
    }

    /**
     * Record the immutable inputs of this run: the selected nodes, their execution fingerprints,
     * and the environment. A later retry compares a fresh configuration against this record, so the
     * nodes that actually ran are the ones recorded, not every task in the file.
     */
    private static PlanManifest manifest(
            String target,
            Path directory,
            PlanManifest.WorkflowRef workflow,
            WorkflowPlan plan,
            int concurrency,
            BashShell shell,
            Map<String, String> fingerprints,
            String parentRunId) {
        var nodes = new LinkedHashMap<String, PlanManifest.Node>();
        for (var task : plan.tasks()) {
            nodes.put(
                    task.id(),
                    new PlanManifest.Node(
                            task.id(),
                            fingerprints.get(task.id()),
                            task.needs(),
                            task.action().key(),
                            task.name().source()));
        }
        return new PlanManifest(
                target,
                directory.toString(),
                concurrency,
                shell.executable().toString(),
                RunService.class.getPackage().getImplementationVersion(),
                parentRunId,
                nodes,
                workflow,
                plan.tags(),
                plan.skipTags());
    }

    /**
     * Publish every successful node to the cross-run reuse index.
     *
     * <p>The index is an optimisation: if an entry cannot be written, a later cached run simply
     * reruns that node, so a failure here must not turn a successful run into a failed one.
     */
    static void recordReuse(RunHistory.Writer history, Map<String, String> fingerprints) {
        var snapshot = history.snapshot();
        for (var task : snapshot.tasks()) {
            if (task.state() != RunHistory.State.SUCCESS) {
                continue;
            }
            var fingerprint = fingerprints.get(task.name());
            if (fingerprint == null) {
                continue;
            }
            try {
                history.store()
                        .recordResult(
                                new io.github.devpulse.storage.model.TaskResult(
                                        history.workspaceId(),
                                        task.name(),
                                        fingerprint,
                                        task.inputDigest() == null ? "" : task.inputDigest(),
                                        snapshot.id(),
                                        task.finishedAt()));
            } catch (IOException ignored) {
                // Losing an index entry only costs a future rerun.
            }
        }
    }
}
