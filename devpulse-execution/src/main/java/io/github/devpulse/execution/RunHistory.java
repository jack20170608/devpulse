package io.github.devpulse.execution;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.typesafe.config.Config;
import com.typesafe.config.ConfigException;
import com.typesafe.config.ConfigFactory;
import com.typesafe.config.ConfigIncludeContext;
import com.typesafe.config.ConfigIncluder;
import com.typesafe.config.ConfigIncluderClasspath;
import com.typesafe.config.ConfigIncluderFile;
import com.typesafe.config.ConfigIncluderURL;
import com.typesafe.config.ConfigObject;
import com.typesafe.config.ConfigParseOptions;
import com.typesafe.config.ConfigRenderOptions;
import com.typesafe.config.ConfigResolveOptions;
import com.typesafe.config.ConfigSyntax;
import com.typesafe.config.ConfigValueFactory;
import io.github.devpulse.bash.TaskHistory;
import io.github.devpulse.bash.TaskLog;
import io.github.devpulse.core.dag.DagDaemon;
import io.github.devpulse.core.dag.DagGraph;
import io.github.devpulse.execution.workflow.TaskOutcome;
import io.github.devpulse.execution.workflow.TaskResult;
import io.github.devpulse.storage.RunStore;
import io.github.devpulse.storage.model.DaemonRecord;
import io.github.devpulse.storage.model.RunRecord;
import io.github.devpulse.storage.model.TaskRecord;
import io.github.devpulse.storage.model.WorkspaceRecord;
import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import tools.jackson.databind.json.JsonMapper;

public final class RunHistory {
    /** Immutable run inputs, written once at start; execution state lives in the run database. */
    private static final String PLAN_FILE = "plan.conf";

    private static final JsonMapper RESULTS = JsonMapper.builder().build();

    public enum State {
        PENDING,
        RUNNING,
        READY,
        SUCCESS,
        FAILED,
        SKIPPED,
        CANCELLED,
        INTERRUPTED
    }

    public record TaskState(
            String id,
            String name,
            List<String> needs,
            State state,
            Instant startedAt,
            Instant finishedAt,
            Integer exitCode,
            String error,
            DagDaemon.Health daemonHealth,
            String daemonError,
            Instant daemonCheckedAt,
            int attempts,
            String inputDigest,
            Map<String, String> outputs,
            String action,
            String displayName,
            TaskResult result,
            TaskOutcome outcome,
            TaskResult.SkipReason skipReason) {
        private TaskState(
                String id,
                String name,
                List<String> needs,
                State state,
                Instant startedAt,
                Instant finishedAt,
                Integer exitCode,
                String error,
                DagDaemon.Health daemonHealth,
                String daemonError,
                Instant daemonCheckedAt,
                int attempts,
                String inputDigest,
                Map<String, String> outputs,
                String action,
                String displayName,
                TaskResult result) {
            this(
                    id,
                    name,
                    needs,
                    state,
                    startedAt,
                    finishedAt,
                    exitCode,
                    error,
                    daemonHealth,
                    daemonError,
                    daemonCheckedAt,
                    attempts,
                    inputDigest,
                    outputs,
                    action,
                    displayName,
                    result,
                    result == null ? null : result.outcome(),
                    result == null ? null : result.skipReason());
        }

        public TaskState(
                String id,
                String name,
                List<String> needs,
                State state,
                Instant startedAt,
                Instant finishedAt,
                Integer exitCode,
                String error,
                DagDaemon.Health daemonHealth,
                String daemonError,
                Instant daemonCheckedAt,
                int attempts,
                String inputDigest,
                Map<String, String> outputs) {
            this(
                    id,
                    name,
                    needs,
                    state,
                    startedAt,
                    finishedAt,
                    exitCode,
                    error,
                    daemonHealth,
                    daemonError,
                    daemonCheckedAt,
                    attempts,
                    inputDigest,
                    outputs,
                    null,
                    null,
                    null);
        }

        @JsonProperty(access = JsonProperty.Access.READ_ONLY)
        public boolean failed() {
            return outcome() == TaskOutcome.FAILED;
        }

        @JsonProperty(access = JsonProperty.Access.READ_ONLY)
        public boolean skipped() {
            return outcome() == TaskOutcome.SKIPPED;
        }

        public TaskState {
            needs = List.copyOf(needs);
            outputs =
                    outputs == null
                            ? Map.of()
                            : Collections.unmodifiableMap(new LinkedHashMap<>(outputs));
        }

        public String logPath() {
            return "logs/" + id + ".log";
        }

        /** Framework events for this task, kept apart from the raw transcript. */
        public String eventLogPath() {
            return "logs/" + id + ".events.log";
        }

        private TaskState finish(State result, Instant time, Integer code, String reason) {
            return new TaskState(
                    id,
                    name,
                    needs,
                    result,
                    startedAt,
                    time,
                    code == null ? exitCode : code,
                    reason,
                    daemonHealth,
                    daemonError,
                    daemonCheckedAt,
                    attempts,
                    inputDigest,
                    outputs,
                    action,
                    displayName,
                    this.result);
        }

        private TaskState produced(
                int count, Map<String, String> values, TaskResult languageResult) {
            return new TaskState(
                    id,
                    name,
                    needs,
                    state,
                    startedAt,
                    finishedAt,
                    exitCode,
                    error,
                    daemonHealth,
                    daemonError,
                    daemonCheckedAt,
                    count,
                    inputDigest,
                    values,
                    action,
                    displayName,
                    languageResult);
        }

        private TaskState withInputDigest(String digest) {
            return new TaskState(
                    id,
                    name,
                    needs,
                    state,
                    startedAt,
                    finishedAt,
                    exitCode,
                    error,
                    daemonHealth,
                    daemonError,
                    daemonCheckedAt,
                    attempts,
                    digest,
                    outputs,
                    action,
                    displayName,
                    result);
        }
    }

    public record Snapshot(
            String id,
            String target,
            String workspace,
            int parallelism,
            long executorPid,
            Instant executorStartedAt,
            Instant startedAt,
            Instant finishedAt,
            State state,
            List<TaskState> tasks) {
        public Snapshot {
            tasks = List.copyOf(tasks);
        }
    }

    public record Observation(Snapshot snapshot, String warning) {}

    private final Path workspace;
    private final Path runs;
    private final String workspaceId;
    private final RunStore store;

    public RunHistory(Path directory, RunStore store) throws IOException {
        this(directory, directory.toRealPath().resolve(".devpulse").resolve("runs"), store);
    }

    public RunHistory(Path directory, Path runs, RunStore store) throws IOException {
        workspace = directory.toRealPath();
        if (!Files.isDirectory(workspace)) {
            throw new IOException("Workspace directory does not exist: " + workspace);
        }
        this.runs = Objects.requireNonNull(runs, "runs").toAbsolutePath().normalize();
        workspaceId =
                UUID.nameUUIDFromBytes(workspace.toString().getBytes(StandardCharsets.UTF_8))
                        .toString();
        this.store = Objects.requireNonNull(store, "store");
    }

    /** The store identity of this workspace, derived from its canonical path. */
    public String workspaceId() {
        return workspaceId;
    }

    private RunStore store() {
        return store;
    }

    public Writer begin(String target, DagGraph graph, int parallelism) throws IOException {
        return begin(target, graph, parallelism, null);
    }

    /**
     * Start a run and record its immutable manifest.
     *
     * <p>The manifest is written once, before any task runs, so a later retry compares
     * configuration fingerprints against a stable record instead of against mutable execution
     * state.
     */
    public Writer begin(String target, DagGraph graph, int parallelism, PlanManifest manifest)
            throws IOException {
        return begin(target, graph, parallelism, manifest, Set.of());
    }

    Writer begin(
            String target,
            DagGraph graph,
            int parallelism,
            PlanManifest manifest,
            Set<String> reused)
            throws IOException {
        var id = UUID.randomUUID().toString();
        var directory = runs.resolve(id);
        Files.createDirectories(directory.resolve("logs"));
        var channel =
                FileChannel.open(
                        directory.resolve("run.lock"),
                        StandardOpenOption.CREATE_NEW,
                        StandardOpenOption.WRITE);
        FileLock lock = null;
        try {
            lock = channel.lock();
            var owner = ProcessHandle.current();
            var tasks =
                    graph.topologicalOrder().stream()
                            .map(key -> {
                                var node = manifest == null ? null : manifest.nodes().get(key.id());
                                return new TaskState(
                                        UUID.randomUUID().toString(),
                                        key.id(),
                                        graph.node(key).needs().stream()
                                                .map(dependency -> dependency.id())
                                                .toList(),
                                        State.PENDING,
                                        null,
                                        null,
                                        null,
                                        null,
                                        null,
                                        null,
                                        null,
                                        0,
                                        null,
                                        Map.of(),
                                        node == null ? null : node.action(),
                                        node == null ? null : node.displayName(),
                                        null);
                            })
                            .toList();
            var snapshot =
                    new Snapshot(
                            id,
                            target,
                            workspace.toString(),
                            parallelism,
                            owner.pid(),
                            owner.info().startInstant().orElse(null),
                            Instant.now(),
                            null,
                            State.RUNNING,
                            tasks);
            var fingerprints = new HashMap<String, String>();
            if (manifest != null) {
                manifest.nodes()
                        .forEach((name, node) -> fingerprints.put(name, node.fingerprint()));
            }
            var opened = store();
            opened.begin(
                    workspaceRecord(),
                    runRecord(snapshot, manifest),
                    taskRecords(snapshot, manifest, reused));
            var writer =
                    new Writer(
                            directory, channel, lock, snapshot, opened, fingerprints, workspaceId);
            if (manifest != null) {
                writePlan(directory, id, manifest);
            }
            return writer;
        } catch (IOException | RuntimeException exception) {
            channel.close();
            throw exception;
        }
    }

    public List<Observation> list() throws IOException {
        var runs = store().runs(workspaceId, Integer.MAX_VALUE);
        if (runs.isEmpty()) {
            return List.of();
        }
        var tasks = store().tasks(runs.stream().map(RunRecord::id).toList());
        var result = new ArrayList<Observation>(runs.size());
        for (var run : runs) {
            if (State.valueOf(run.state()) == State.RUNNING) {
                // A running record needs the executor-lock probe, which is per run.
                result.add(observe(run.id()));
            } else {
                result.add(
                        new Observation(
                                snapshotOf(run, tasks.getOrDefault(run.id(), List.of())), null));
            }
        }
        return List.copyOf(result);
    }

    /**
     * The newest recorded run, or empty when the workspace has none.
     *
     * <p>Callers that show only the latest run must use this instead of {@link #list()}: the full
     * list observes every recorded run, so its cost grows with the history, while this reads one.
     */
    public Optional<Observation> latest() throws IOException {
        var newest = store().runs(workspaceId, 1);
        if (newest.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(observe(newest.getFirst().id()));
    }

    /**
     * Read a run's immutable manifest.
     *
     * @throws IOException when the run has no manifest, which makes it ineligible for a retry
     */
    public PlanManifest plan(String id) throws IOException {
        if (!validId(id)) {
            throw new IOException("Invalid run ID: " + id);
        }
        var file = runs.resolve(id).resolve(PLAN_FILE);
        if (!Files.isRegularFile(file)) {
            throw new IOException("Run " + id + " has no plan manifest and cannot be retried.");
        }
        try {
            var config = readConfig(file);
            if (config.getInt("version") != 1) {
                throw new IOException("Unsupported plan manifest version in " + file);
            }
            var nodes = new LinkedHashMap<String, PlanManifest.Node>();
            for (var item : config.getConfigList("nodes")) {
                var name = item.getString("name");
                nodes.put(
                        name,
                        new PlanManifest.Node(
                                name,
                                item.getString("fingerprint"),
                                item.getStringList("needs"),
                                item.hasPath("action") ? item.getString("action") : null,
                                item.hasPath("displayName")
                                        ? item.getString("displayName")
                                        : null));
            }
            return new PlanManifest(
                    config.getString("target"),
                    config.getString("workspace"),
                    config.getInt("parallelism"),
                    config.hasPath("bash") ? config.getString("bash") : null,
                    config.hasPath("toolVersion") ? config.getString("toolVersion") : null,
                    config.hasPath("parentRunId") ? config.getString("parentRunId") : null,
                    nodes,
                    config.hasPath("workflow")
                            ? new PlanManifest.WorkflowRef(
                                    config.getString("workflow.id"),
                                    config.getString("workflow.path"),
                                    config.hasPath("workflow.revision")
                                            ? config.getInt("workflow.revision")
                                            : null,
                                    config.hasPath("workflow.hash")
                                            ? config.getString("workflow.hash")
                                            : null,
                                    config.hasPath("workflow.source")
                                            ? config.getString("workflow.source")
                                            : null,
                                    config.hasPath("workflow.content")
                                            ? config.getString("workflow.content")
                                            : null)
                            : null,
                    config.hasPath("tags") ? config.getStringList("tags") : List.of(),
                    config.hasPath("skipTags") ? config.getStringList("skipTags") : List.of());
        } catch (ConfigException exception) {
            throw new IOException(
                    "Cannot read plan manifest " + file + ": " + exception.getMessage(), exception);
        }
    }

    public Observation get(String id) throws IOException {
        if (!validId(id)) {
            throw new IOException("Invalid run ID: " + id);
        }
        var run = store().run(id);
        if (run.isEmpty() || !workspaceId.equals(run.get().workspaceId())) {
            throw new IOException("Run not found: " + id);
        }
        return observe(id);
    }

    public Path logFile(Snapshot snapshot, TaskState task) {
        return runs.resolve(snapshot.id()).resolve("logs").resolve(task.id() + ".log");
    }

    public Path runDirectory(Snapshot snapshot) {
        return runs.resolve(snapshot.id());
    }

    private Observation observe(String id) throws IOException {
        var directory = runs.resolve(id);
        var snapshot = read(id);
        if (snapshot.state() != State.RUNNING) {
            return new Observation(snapshot, null);
        }
        var recovering = false;
        try (var channel =
                FileChannel.open(
                        directory.resolve("run.lock"),
                        StandardOpenOption.CREATE,
                        StandardOpenOption.WRITE)) {
            try (var lock = channel.tryLock()) {
                if (lock == null) {
                    return new Observation(snapshot, null);
                }
                snapshot = read(id);
                if (snapshot.state() != State.RUNNING) {
                    return new Observation(snapshot, null);
                }
                var owner = ProcessHandle.of(snapshot.executorPid());
                if (owner.isPresent() && owner.get().isAlive()) {
                    var started = owner.get().info().startInstant();
                    if (snapshot.executorStartedAt() == null
                            || started.isEmpty()
                            || started.get().equals(snapshot.executorStartedAt())) {
                        return new Observation(
                                snapshot,
                                "Executor may still be alive without its lock."
                                        + " The result is uncertain.");
                    }
                }
                var interrupted = finish(snapshot, State.INTERRUPTED);
                recovering = true;
                persist(interrupted);
                return new Observation(
                        interrupted, "Recovered an unfinished run after executor exit.");
            } catch (OverlappingFileLockException exception) {
                return new Observation(snapshot, null);
            }
        } catch (IOException exception) {
            if (recovering) {
                throw new IOException(
                        "Could not persist recovered run "
                                + snapshot.id()
                                + ": "
                                + exception.getMessage(),
                        exception);
            }
            return new Observation(
                    snapshot, "Could not verify or recover this run: " + exception.getMessage());
        }
    }

    private WorkspaceRecord workspaceRecord() {
        var now = Instant.now();
        var name =
                workspace.getFileName() == null
                        ? workspace.toString()
                        : workspace.getFileName().toString();
        return new WorkspaceRecord(workspaceId, workspace.toString(), name, now, now);
    }

    private RunRecord runRecord(Snapshot snapshot, PlanManifest manifest) {
        var workflow = manifest == null ? null : manifest.workflow();
        return new RunRecord(
                snapshot.id(),
                workspaceId,
                snapshot.target(),
                snapshot.parallelism(),
                snapshot.state().name(),
                null,
                snapshot.startedAt(),
                snapshot.startedAt(),
                snapshot.finishedAt(),
                snapshot.executorPid(),
                snapshot.executorStartedAt(),
                null,
                manifest == null ? null : manifest.bash(),
                manifest == null ? null : manifest.toolVersion(),
                manifest == null ? null : manifest.parentRunId(),
                workflow == null ? null : workflow.id(),
                workflow == null ? null : workflow.path(),
                workflow == null ? null : workflow.revision(),
                workflow == null ? null : workflow.hash());
    }

    private static List<TaskRecord> taskRecords(
            Snapshot snapshot, PlanManifest manifest, Set<String> reused) {
        var result = new ArrayList<TaskRecord>(snapshot.tasks().size());
        for (var index = 0; index < snapshot.tasks().size(); index++) {
            var task = snapshot.tasks().get(index);
            var node = manifest == null ? null : manifest.nodes().get(task.name());
            result.add(
                    new TaskRecord(
                            snapshot.id(),
                            task.name(),
                            task.id(),
                            index,
                            node == null ? null : node.fingerprint(),
                            task.state().name(),
                            task.exitCode(),
                            task.error(),
                            null,
                            task.startedAt(),
                            task.finishedAt(),
                            task.logPath(),
                            reused.contains(task.name()) ? manifest.parentRunId() : null,
                            task.attempts() == 0 ? null : task.attempts(),
                            task.inputDigest(),
                            task.action(),
                            task.displayName(),
                            null,
                            null,
                            null,
                            task.needs()));
        }
        return result;
    }

    private static TaskRecord taskRecord(
            Snapshot snapshot, TaskState task, Map<String, String> fingerprints) {
        return new TaskRecord(
                snapshot.id(),
                task.name(),
                task.id(),
                snapshot.tasks().indexOf(task),
                fingerprints.get(task.name()),
                task.state().name(),
                task.exitCode(),
                task.error(),
                null,
                task.startedAt(),
                task.finishedAt(),
                task.logPath(),
                null,
                task.result() == null && task.attempts() == 0 ? null : task.attempts(),
                task.inputDigest(),
                task.action(),
                task.displayName(),
                task.outcome() == null ? null : task.outcome().name(),
                task.skipReason() == null ? null : task.skipReason().name(),
                task.result() == null ? null : RESULTS.writeValueAsString(task.result()),
                task.needs());
    }

    /** Persist a whole snapshot, used when recovery rewrites several tasks at once. */
    private void persist(Snapshot snapshot) throws IOException {
        var opened = store();
        opened.finishRun(snapshot.id(), snapshot.state().name(), snapshot.finishedAt());
        for (var task : snapshot.tasks()) {
            opened.updateTaskState(taskRecord(snapshot, task, Map.of()));
        }
    }

    private Snapshot read(String id) throws IOException {
        var run = store().run(id).orElseThrow(() -> new IOException("Run not found: " + id));
        return snapshotOf(run, store().tasks(id), store().daemons(id), store().outputs(id), true);
    }

    /** A snapshot for a list view: daemon health and task outputs are left out to keep it cheap. */
    private Snapshot snapshotOf(RunRecord run, List<TaskRecord> tasks) {
        return snapshotOf(run, tasks, Map.of(), Map.of(), false);
    }

    private Snapshot snapshotOf(
            RunRecord run,
            List<TaskRecord> tasks,
            Map<String, List<DaemonRecord>> daemons,
            Map<String, Map<String, String>> outputs,
            boolean detail) {
        var states = new ArrayList<TaskState>(tasks.size());
        for (var task : tasks) {
            states.add(
                    taskState(
                            task,
                            daemons.getOrDefault(task.taskId(), List.of()),
                            outputs.getOrDefault(task.name(), Map.of()),
                            detail));
        }
        return new Snapshot(
                run.id(),
                run.target(),
                workspace.toString(),
                run.parallelism(),
                run.workerPid() == null ? 0L : run.workerPid(),
                run.workerStartedAt(),
                run.startedAt() == null ? run.queuedAt() : run.startedAt(),
                run.finishedAt(),
                State.valueOf(run.state()),
                states);
    }

    private static TaskState taskState(
            TaskRecord task,
            List<DaemonRecord> instances,
            Map<String, String> outputs,
            boolean detail) {
        var latest = instances.isEmpty() ? null : instances.getLast();
        return new TaskState(
                task.taskId(),
                task.name(),
                task.needs(),
                State.valueOf(task.state()),
                task.startedAt(),
                task.finishedAt(),
                task.exitCode(),
                task.error(),
                latest == null || latest.health() == null
                        ? null
                        : DagDaemon.Health.valueOf(latest.health()),
                latest == null ? null : latest.healthError(),
                latest == null ? null : latest.checkedAt(),
                task.attempts() == null ? 0 : task.attempts(),
                task.inputDigest(),
                outputs,
                task.action(),
                task.displayName(),
                detail ? decodeResult(task) : null,
                task.outcome() == null ? null : TaskOutcome.valueOf(task.outcome()),
                task.skipReason() == null
                        ? null
                        : TaskResult.SkipReason.valueOf(task.skipReason()));
    }

    private static TaskResult decodeResult(TaskRecord task) {
        if (task.resultJson() == null) return null;
        try {
            var result = RESULTS.readValue(task.resultJson(), TaskResult.class);
            return result != null
                            && result.outcome().name().equals(task.outcome())
                            && Objects.equals(task.exitCode(), result.rc())
                            && Objects.equals(task.attempts(), result.attempts())
                            && Objects.equals(
                                    task.skipReason(),
                                    result.skipReason() == null ? null : result.skipReason().name())
                    ? result
                    : null;
        } catch (tools.jackson.core.JacksonException invalid) {
            // Incomplete snapshots are not eligible for retry reuse.
            return null;
        }
    }

    private static Snapshot finish(Snapshot snapshot, State result) {
        var now = Instant.now();
        var tasks =
                snapshot.tasks().stream()
                        .map(task -> {
                            if (task.state() == State.PENDING) {
                                return task.finish(
                                        State.SKIPPED, now, null, "Task was not started.");
                            }
                            if (task.state() == State.RUNNING) {
                                var state =
                                        result == State.CANCELLED
                                                ? State.CANCELLED
                                                : State.INTERRUPTED;
                                return task.finish(
                                        state,
                                        now,
                                        null,
                                        "Execution ended without a confirmed task result.");
                            }
                            return task;
                        })
                        .toList();
        return new Snapshot(
                snapshot.id(),
                snapshot.target(),
                snapshot.workspace(),
                snapshot.parallelism(),
                snapshot.executorPid(),
                snapshot.executorStartedAt(),
                snapshot.startedAt(),
                now,
                result,
                tasks);
    }

    private static void writePlan(Path directory, String runId, PlanManifest manifest)
            throws IOException {
        var data = new LinkedHashMap<String, Object>();
        data.put("version", 1);
        data.put("runId", runId);
        data.put("target", manifest.target());
        data.put("workspace", manifest.workspace());
        data.put("parallelism", manifest.parallelism());
        put(data, "bash", manifest.bash());
        put(data, "toolVersion", manifest.toolVersion());
        put(data, "parentRunId", manifest.parentRunId());
        var workflow = manifest.workflow();
        if (workflow != null) {
            var ref = new LinkedHashMap<String, Object>();
            put(ref, "id", workflow.id());
            put(ref, "path", workflow.path());
            put(ref, "revision", workflow.revision());
            put(ref, "hash", workflow.hash());
            put(ref, "source", workflow.source());
            put(ref, "content", workflow.content());
            data.put("workflow", ref);
        }
        var nodes = new ArrayList<Map<String, Object>>();
        for (var node : manifest.nodes().values()) {
            var item = new LinkedHashMap<String, Object>();
            item.put("name", node.name());
            item.put("fingerprint", node.fingerprint());
            item.put("needs", node.needs());
            put(item, "action", node.action());
            put(item, "displayName", node.displayName());
            nodes.add(item);
        }
        data.put("nodes", nodes);
        data.put("tags", manifest.tags());
        data.put("skipTags", manifest.skipTags());
        writeData(directory.resolve(PLAN_FILE), data);
    }

    static Config readConfig(Path file) throws IOException {
        return ConfigFactory.parseString(
                        Files.readString(file, StandardCharsets.UTF_8),
                        ConfigParseOptions.defaults()
                                .setSyntax(ConfigSyntax.CONF)
                                .setOriginDescription(file.toString())
                                .setAllowMissing(false)
                                .setIncluder(new NoIncludes()))
                .resolve(ConfigResolveOptions.noSystem());
    }

    static void writeData(Path file, Map<String, Object> data) throws IOException {
        var text =
                ConfigValueFactory.fromMap(data)
                                .render(
                                        ConfigRenderOptions.defaults()
                                                .setJson(false)
                                                .setComments(false)
                                                .setOriginComments(false))
                        + "\n";
        var temporary = Files.createTempFile(file.getParent(), "state-", ".tmp");
        try {
            try (var channel =
                    FileChannel.open(
                            temporary,
                            StandardOpenOption.WRITE,
                            StandardOpenOption.TRUNCATE_EXISTING)) {
                var bytes = ByteBuffer.wrap(text.getBytes(StandardCharsets.UTF_8));
                while (bytes.hasRemaining()) {
                    channel.write(bytes);
                }
                channel.force(true);
            }
            replaceSnapshot(temporary, file);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static void replaceSnapshot(Path temporary, Path destination) throws IOException {
        for (var attempt = 0; ; attempt++) {
            try {
                Files.move(
                        temporary,
                        destination,
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
                return;
            } catch (AccessDeniedException exception) {
                // Windows readers can briefly block atomic replacement.
                if (attempt >= 10) {
                    throw exception;
                }
                try {
                    Thread.sleep(20);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IOException("State replacement interrupted.", interrupted);
                }
            }
        }
    }

    private static void put(Map<String, Object> data, String key, Object value) {
        if (value != null) {
            data.put(key, value instanceof Instant ? value.toString() : value);
        }
    }

    private static boolean validId(String value) {
        try {
            return UUID.fromString(value).toString().equals(value);
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    public static final class Writer implements AutoCloseable, TaskHistory {
        private final Path directory;
        private final FileChannel channel;
        private final FileLock lock;
        private final RunStore store;
        private final Map<String, String> fingerprints;
        private final String workspaceId;
        private Snapshot snapshot;

        private Writer(
                Path directory,
                FileChannel channel,
                FileLock lock,
                Snapshot snapshot,
                RunStore store,
                Map<String, String> fingerprints,
                String workspaceId) {
            this.directory = directory;
            this.channel = channel;
            this.lock = lock;
            this.snapshot = snapshot;
            this.store = store;
            this.fingerprints = fingerprints;
            this.workspaceId = workspaceId;
        }

        public String id() {
            return snapshot.id();
        }

        /** The store identity of the workspace this run belongs to. */
        public String workspaceId() {
            return workspaceId;
        }

        /** The store backing this run, so a caller can consult the cross-run reuse index. */
        public RunStore store() {
            return store;
        }

        /** The current in-memory state of the run. */
        public Snapshot snapshot() {
            return snapshot;
        }

        public Path directory() {
            return directory;
        }

        public synchronized String taskId(String name) {
            return task(name).id();
        }

        public synchronized void started(String name) throws IOException {
            if (snapshot.state() != State.RUNNING) {
                throw new IOException("Run has already ended.");
            }
            var task = task(name);
            if (task.state() == State.RUNNING) {
                return;
            }
            update(
                    new TaskState(
                            task.id(),
                            name,
                            task.needs(),
                            State.RUNNING,
                            Instant.now(),
                            null,
                            null,
                            null,
                            task.daemonHealth(),
                            task.daemonError(),
                            task.daemonCheckedAt(),
                            task.attempts(),
                            task.inputDigest(),
                            task.outputs(),
                            task.action(),
                            task.displayName(),
                            task.result()));
            saveTask(name);
        }

        public synchronized TaskLog openLog(String name) throws IOException {
            return openLog(name, false);
        }

        @Override
        public synchronized TaskLog openLog(String name, boolean append) throws IOException {
            var task = task(name);
            var options =
                    append
                            ? new java.nio.file.OpenOption[] {
                                StandardOpenOption.CREATE,
                                StandardOpenOption.APPEND,
                                StandardOpenOption.WRITE
                            }
                            : new java.nio.file.OpenOption[] {
                                StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE
                            };
            var transcript =
                    Files.newBufferedWriter(
                            directory.resolve(task.logPath()), StandardCharsets.UTF_8, options);
            var events =
                    Files.newBufferedWriter(
                            directory.resolve(task.eventLogPath()),
                            StandardCharsets.UTF_8,
                            options);
            return new TaskLogSink(transcript, events);
        }

        public synchronized void processExited(String name, int exitCode) throws IOException {
            if (snapshot.state() == State.RUNNING) {
                var task = task(name);
                update(
                        new TaskState(
                                task.id(),
                                name,
                                task.needs(),
                                task.state(),
                                task.startedAt(),
                                task.finishedAt(),
                                exitCode,
                                task.error(),
                                task.daemonHealth(),
                                task.daemonError(),
                                task.daemonCheckedAt(),
                                task.attempts(),
                                task.inputDigest(),
                                task.outputs(),
                                task.action(),
                                task.displayName(),
                                task.result()));
                saveTask(name);
            }
        }

        public synchronized void completed(
                String name, State state, Integer exitCode, String error, Instant time)
                throws IOException {
            completed(name, state, exitCode, error, time, 0, Map.of());
        }

        /**
         * Record a task's final state together with how many attempts it took and the outputs it
         * produced. Outputs are written before the state, so a task never reads as successful
         * without them.
         */
        public synchronized void completed(
                String name,
                State state,
                Integer exitCode,
                String error,
                Instant time,
                int attempts,
                Map<String, String> outputs)
                throws IOException {
            completed(name, state, exitCode, error, time, attempts, outputs, null);
        }

        synchronized void completed(
                String name,
                State state,
                Integer exitCode,
                String error,
                Instant time,
                int attempts,
                Map<String, String> outputs,
                TaskResult result)
                throws IOException {
            if (snapshot.state() == State.RUNNING) {
                update(
                        task(name)
                                .finish(state, time, exitCode, error)
                                .produced(attempts, outputs, result));
                if (!outputs.isEmpty()) {
                    store.recordOutputs(snapshot.id(), name, outputs);
                }
                saveTask(name);
            }
        }

        @Override
        public synchronized void inputDigest(String name, String digest) throws IOException {
            if (snapshot.state() == State.RUNNING) {
                update(task(name).withInputDigest(digest));
                saveTask(name);
            }
        }

        public synchronized void ended(State state) throws IOException {
            if (snapshot.state() == State.RUNNING) {
                snapshot = finish(snapshot, state);
                save();
            }
        }

        public synchronized void daemonChecked(
                String name, DagDaemon.Health health, String error, Instant time)
                throws IOException {
            if (snapshot.state() == State.RUNNING) {
                var task = task(name);
                update(
                        new TaskState(
                                task.id(),
                                name,
                                task.needs(),
                                task.state(),
                                task.startedAt(),
                                task.finishedAt(),
                                task.exitCode(),
                                task.error(),
                                health,
                                error,
                                time,
                                task.attempts(),
                                task.inputDigest(),
                                task.outputs(),
                                task.action(),
                                task.displayName(),
                                task.result()));
                saveTask(name);
                store.recordDaemonHealth(snapshot.id(), task.id(), health.name(), error, time);
            }
        }

        private TaskState task(String name) {
            return snapshot.tasks().stream()
                    .filter(task -> task.name().equals(name))
                    .findFirst()
                    .orElseThrow();
        }

        private void update(TaskState replacement) {
            var tasks =
                    snapshot.tasks().stream()
                            .map(task ->
                                    task.name().equals(replacement.name()) ? replacement : task)
                            .toList();
            snapshot =
                    new Snapshot(
                            snapshot.id(),
                            snapshot.target(),
                            snapshot.workspace(),
                            snapshot.parallelism(),
                            snapshot.executorPid(),
                            snapshot.executorStartedAt(),
                            snapshot.startedAt(),
                            snapshot.finishedAt(),
                            snapshot.state(),
                            tasks);
        }

        /** Persist one task after a state change; the other tasks are untouched. */
        private void saveTask(String name) throws IOException {
            store.updateTaskState(taskRecord(snapshot, task(name), fingerprints));
        }

        /** Persist the whole snapshot, used once when the run ends and several tasks change. */
        private void save() throws IOException {
            store.finishRun(snapshot.id(), snapshot.state().name(), snapshot.finishedAt());
            for (var task : snapshot.tasks()) {
                store.updateTaskState(taskRecord(snapshot, task, fingerprints));
            }
        }

        @Override
        public void close() throws IOException {
            try {
                lock.release();
            } finally {
                channel.close();
            }
        }
    }

    private static final class NoIncludes
            implements ConfigIncluder,
                    ConfigIncluderFile,
                    ConfigIncluderClasspath,
                    ConfigIncluderURL {
        @Override
        public ConfigIncluder withFallback(ConfigIncluder fallback) {
            return this;
        }

        @Override
        public ConfigObject include(ConfigIncludeContext context, String name) {
            throw denied();
        }

        @Override
        public ConfigObject includeFile(ConfigIncludeContext context, File file) {
            throw denied();
        }

        @Override
        public ConfigObject includeResources(ConfigIncludeContext context, String name) {
            throw denied();
        }

        @Override
        public ConfigObject includeURL(ConfigIncludeContext context, URL url) {
            throw denied();
        }

        private static ConfigException denied() {
            return new ConfigException.Generic("Includes are not allowed in generated run state.");
        }
    }
}
