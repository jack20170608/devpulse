package io.github.devpulse.storage.jdbi;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import io.github.devpulse.storage.RunQueries;
import io.github.devpulse.storage.RunStore;
import io.github.devpulse.storage.WorkflowConflictException;
import io.github.devpulse.storage.WorkflowStore;
import io.github.devpulse.storage.jdbi.dao.DaemonInstanceDao;
import io.github.devpulse.storage.jdbi.dao.RunDao;
import io.github.devpulse.storage.jdbi.dao.TaskDao;
import io.github.devpulse.storage.jdbi.dao.TaskEdgeDao;
import io.github.devpulse.storage.jdbi.dao.TaskOutputDao;
import io.github.devpulse.storage.jdbi.dao.TaskResultDao;
import io.github.devpulse.storage.jdbi.dao.WorkflowDao;
import io.github.devpulse.storage.jdbi.dao.WorkflowRevisionDao;
import io.github.devpulse.storage.jdbi.dao.WorkspaceDao;
import io.github.devpulse.storage.model.DaemonRecord;
import io.github.devpulse.storage.model.RunKey;
import io.github.devpulse.storage.model.RunRecord;
import io.github.devpulse.storage.model.RunSummary;
import io.github.devpulse.storage.model.TaskEdgeRecord;
import io.github.devpulse.storage.model.TaskKey;
import io.github.devpulse.storage.model.TaskRecord;
import io.github.devpulse.storage.model.TaskResult;
import io.github.devpulse.storage.model.WorkflowKey;
import io.github.devpulse.storage.model.WorkflowRecord;
import io.github.devpulse.storage.model.WorkflowRevisionKey;
import io.github.devpulse.storage.model.WorkflowRevisionRecord;
import io.github.devpulse.storage.model.WorkspaceRecord;
import io.github.devpulse.storage.schema.Schema;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jdbi.v3.core.Jdbi;
import org.jdbi.v3.core.JdbiException;

/**
 * The {@link RunStore} implementation: one database, one DAO per table.
 *
 * <p>Every statement lives with the table it belongs to; this class only orders the calls and
 * translates JDBI failures into {@link IOException}. The method worth reading is {@link #begin},
 * which writes the workspace, the run, its tasks and their edges in one transaction so a failed
 * start leaves no row behind.
 */
public final class JdbiRunStore implements RunStore, WorkflowStore {

    private final Jdbi jdbi;
    private final WorkspaceDao workspaceDao;
    private final RunDao runDao;
    private final TaskDao taskDao;
    private final TaskEdgeDao edgeDao;
    private final TaskResultDao resultDao;
    private final TaskOutputDao outputDao;
    private final DaemonInstanceDao daemonDao;
    private final WorkflowDao workflowDao;
    private final WorkflowRevisionDao workflowRevisionDao;

    /** Set when this store owns a connection pool that {@link #close()} must release. */
    private final AutoCloseable closeable;

    private JdbiRunStore(Jdbi jdbi) {
        this(jdbi, null);
    }

    private JdbiRunStore(Jdbi jdbi, AutoCloseable closeable) {
        this.jdbi = jdbi;
        this.closeable = closeable;
        this.workspaceDao = new WorkspaceDao(jdbi);
        this.runDao = new RunDao(jdbi);
        this.taskDao = new TaskDao(jdbi);
        this.edgeDao = new TaskEdgeDao(jdbi);
        this.resultDao = new TaskResultDao(jdbi);
        this.outputDao = new TaskOutputDao(jdbi);
        this.daemonDao = new DaemonInstanceDao(jdbi);
        this.workflowDao = new WorkflowDao(jdbi);
        this.workflowRevisionDao = new WorkflowRevisionDao(jdbi);
    }

    /** Open or create a store backed by one H2 file. */
    public static JdbiRunStore open(Path file) throws IOException {
        return open("jdbc:h2:file:" + file.toAbsolutePath().toString().replace('\\', '/'));
    }

    /**
     * Open a store by JDBC URL.
     *
     * <p>An in-memory H2 URL must include {@code DB_CLOSE_DELAY=-1}: JDBI uses a connection per
     * call, so without it the database would disappear between calls.
     */
    public static JdbiRunStore open(String jdbcUrl) throws IOException {
        return new JdbiRunStore(Jdbi.create(jdbcUrl, "sa", ""));
    }

    /** Connections the pool keeps for a long-running caller. */
    private static final int POOL_SIZE = 4;

    /**
     * Open a store behind a small connection pool.
     *
     * <p>A CLI command opens the store once and exits, so a pool would only add threads it never
     * uses. A server does the opposite: without a pool every query opens a new H2 connection, which
     * serialises badly under concurrent requests. Callers of this factory must close the store to
     * release the pool.
     */
    public static JdbiRunStore pooled(String jdbcUrl) {
        var config = new HikariConfig();
        config.setJdbcUrl(jdbcUrl);
        config.setUsername("sa");
        config.setPassword("");
        config.setMaximumPoolSize(POOL_SIZE);
        config.setPoolName("devpulse-store");
        var dataSource = new HikariDataSource(config);
        return new JdbiRunStore(Jdbi.create(dataSource), dataSource);
    }

    /** Pooled variant of {@link #open(Path)}. */
    public static JdbiRunStore pooled(Path file) {
        return pooled("jdbc:h2:file:" + file.toAbsolutePath().toString().replace('\\', '/'));
    }

    /**
     * The read side for listings and dashboards.
     *
     * <p>Shares this store's connections but not its types: {@link RunQueries} returns {@link
     * RunSummary}, so a list column never forces a change to {@link RunRecord}.
     */
    public RunQueries queries() {
        return new JdbiRunQueries(jdbi);
    }

    @Override
    public void migrate() throws IOException {
        Schema.migrate(jdbi);
    }

    @Override
    public int schemaVersion() throws IOException {
        return Schema.currentVersion(jdbi);
    }

    @Override
    public void begin(WorkspaceRecord workspace, RunRecord run, List<TaskRecord> tasks)
            throws IOException {
        try {
            jdbi.useTransaction(handle -> {
                workspaceDao.upsert(handle, workspace);
                runDao.invokeCreate(run).withHandle(handle);
                for (var task : tasks) {
                    taskDao.invokeCreate(task).withHandle(handle);
                }
                // Edges last: both endpoints must exist, and the table enforces that.
                for (var task : tasks) {
                    var needs = task.needs();
                    for (var index = 0; index < needs.size(); index++) {
                        edgeDao.invokeCreate(
                                        new TaskEdgeRecord(
                                                task.runId(), task.name(), needs.get(index), index))
                                .withHandle(handle);
                    }
                }
            });
        } catch (JdbiException exception) {
            throw wrap(exception);
        }
    }

    @Override
    public void updateTask(TaskRecord task) throws IOException {
        try {
            taskDao.update(new TaskKey(task.runId(), task.name()), task);
        } catch (JdbiException exception) {
            throw wrap(exception);
        }
    }

    @Override
    public void updateTaskState(TaskRecord task) throws IOException {
        try {
            taskDao.updateState(task);
        } catch (JdbiException exception) {
            throw wrap(exception);
        }
    }

    @Override
    public void finishRun(String runId, String state, Instant finishedAt) throws IOException {
        try {
            runDao.finish(runId, state, finishedAt);
        } catch (JdbiException exception) {
            throw wrap(exception);
        }
    }

    @Override
    public Optional<RunRecord> run(String runId) throws IOException {
        try {
            return runDao.findOne(new RunKey(runId));
        } catch (JdbiException exception) {
            throw wrap(exception);
        }
    }

    @Override
    public List<RunRecord> runs(String workspaceId, int limit) throws IOException {
        try {
            return runDao.list(workspaceId, limit);
        } catch (JdbiException exception) {
            throw wrap(exception);
        }
    }

    @Override
    public Optional<WorkspaceRecord> workspace(String id) throws IOException {
        try {
            return workspaceDao.find(id);
        } catch (JdbiException exception) {
            throw wrap(exception);
        }
    }

    @Override
    public List<TaskRecord> tasks(String runId) throws IOException {
        try {
            var needs = needsByTask(edgeDao.byRun(runId));
            var result = new ArrayList<TaskRecord>();
            for (var task : taskDao.listByRun(runId)) {
                result.add(withNeeds(task, needs.getOrDefault(task.name(), List.of())));
            }
            return List.copyOf(result);
        } catch (JdbiException exception) {
            throw wrap(exception);
        }
    }

    @Override
    public Map<String, List<TaskRecord>> tasks(List<String> runIds) throws IOException {
        if (runIds.isEmpty()) {
            return Map.of();
        }
        try {
            var needsByRun = new HashMap<String, Map<String, List<String>>>();
            for (var edge : edgeDao.byRuns(runIds)) {
                needsByRun
                        .computeIfAbsent(edge.runId(), id -> new HashMap<>())
                        .computeIfAbsent(edge.dependentName(), name -> new ArrayList<>())
                        .add(edge.prerequisiteName());
            }
            var grouped = new LinkedHashMap<String, List<TaskRecord>>();
            for (var task : taskDao.listByRuns(runIds)) {
                var needs =
                        needsByRun
                                .getOrDefault(task.runId(), Map.of())
                                .getOrDefault(task.name(), List.of());
                grouped.computeIfAbsent(task.runId(), id -> new ArrayList<>())
                        .add(withNeeds(task, needs));
            }
            var result = new LinkedHashMap<String, List<TaskRecord>>();
            for (var entry : grouped.entrySet()) {
                result.put(entry.getKey(), List.copyOf(entry.getValue()));
            }
            return Map.copyOf(result);
        } catch (JdbiException exception) {
            throw wrap(exception);
        }
    }

    @Override
    public Optional<TaskResult> successfulResult(
            String workspaceId, String name, String fingerprint, String inputDigest)
            throws IOException {
        try {
            return resultDao.successful(workspaceId, name, fingerprint, inputDigest);
        } catch (JdbiException exception) {
            throw wrap(exception);
        }
    }

    @Override
    public void recordOutputs(String runId, String name, Map<String, String> outputs)
            throws IOException {
        try {
            outputDao.replace(runId, name, outputs);
        } catch (JdbiException exception) {
            throw wrap(exception);
        }
    }

    @Override
    public Map<String, Map<String, String>> outputs(String runId) throws IOException {
        try {
            return outputDao.byRun(runId);
        } catch (JdbiException exception) {
            throw wrap(exception);
        }
    }

    @Override
    public void recordResult(TaskResult result) throws IOException {
        try {
            resultDao.merge(result);
        } catch (JdbiException exception) {
            throw wrap(exception);
        }
    }

    @Override
    public void recordDaemon(DaemonRecord record) throws IOException {
        try {
            daemonDao.merge(record);
        } catch (JdbiException exception) {
            throw wrap(exception);
        }
    }

    @Override
    public List<DaemonRecord> daemons(String runId, String taskId) throws IOException {
        try {
            return daemonDao.byTask(runId, taskId);
        } catch (JdbiException exception) {
            throw wrap(exception);
        }
    }

    @Override
    public Map<String, List<DaemonRecord>> daemons(String runId) throws IOException {
        try {
            return daemonDao.byRun(runId);
        } catch (JdbiException exception) {
            throw wrap(exception);
        }
    }

    public boolean anyUnstoppedDaemon(java.util.function.Predicate<DaemonRecord> predicate)
            throws IOException {
        try {
            return daemonDao.anyUnstopped(predicate);
        } catch (JdbiException exception) {
            throw wrap(exception);
        }
    }

    @Override
    public void recordDaemonHealth(
            String runId, String taskId, String health, String error, Instant checkedAt)
            throws IOException {
        try {
            daemonDao.updateHealth(runId, taskId, health, error, checkedAt);
        } catch (JdbiException exception) {
            throw wrap(exception);
        }
    }

    @Override
    public WorkflowRecord push(
            WorkspaceRecord workspace,
            String workflowId,
            String name,
            String content,
            Integer baseRevision)
            throws IOException {
        if (workflowId == null || !workflowId.matches("[a-z][a-z0-9_-]*")) {
            throw new IllegalArgumentException(
                    "workflow id must match [a-z][a-z0-9_-]*: " + workflowId);
        }
        if (content == null || content.isBlank()) {
            throw new IllegalArgumentException("Workflow content must not be blank.");
        }
        if (content.getBytes(StandardCharsets.UTF_8).length > MAX_CONTENT_BYTES) {
            throw new IllegalArgumentException(
                    "Workflow content must not exceed " + MAX_CONTENT_BYTES + " bytes.");
        }
        var hash = ContentHash.sha256(content);
        var displayName = name == null || name.isBlank() ? null : name;
        try {
            return jdbi.inTransaction(handle -> {
                workspaceDao.upsert(handle, workspace);
                var current =
                        handle.createQuery(
                                        "SELECT * FROM workflow "
                                                + "WHERE workspace_id = :workspaceId "
                                                + "AND workflow_id = :workflowId "
                                                + "FOR UPDATE")
                                .bind("workspaceId", workspace.id())
                                .bind("workflowId", workflowId)
                                .mapTo(WorkflowRecord.class)
                                .findOne();
                if (current.isPresent()
                        && baseRevision != null
                        && baseRevision != current.get().revision()) {
                    throw new WorkflowConflictException(current.get());
                }
                var revision = current.map(head -> head.revision() + 1).orElse(1);
                var now = Instant.now();
                var createdAt = current.map(WorkflowRecord::createdAt).orElse(now);
                var update =
                        handle.createUpdate(
                                "MERGE INTO workflow (workspace_id, workflow_id, name, "
                                        + "content, content_hash, revision, created_at, "
                                        + "updated_at) KEY (workspace_id, workflow_id) "
                                        + "VALUES (:workspaceId, :workflowId, :name, "
                                        + ":content, :contentHash, :revision, :createdAt, "
                                        + ":updatedAt)");
                Bindings.text(update, "workspaceId", workspace.id());
                Bindings.text(update, "workflowId", workflowId);
                Bindings.text(update, "name", displayName);
                Bindings.text(update, "content", content);
                Bindings.text(update, "contentHash", hash);
                Bindings.number(update, "revision", revision);
                Bindings.instant(update, "createdAt", createdAt);
                Bindings.instant(update, "updatedAt", now);
                update.execute();
                workflowRevisionDao
                        .invokeCreate(
                                new WorkflowRevisionRecord(
                                        workspace.id(), workflowId, revision, content, hash, now))
                        .withHandle(handle);
                return new WorkflowRecord(
                        workspace.id(),
                        workflowId,
                        displayName,
                        content,
                        hash,
                        revision,
                        createdAt,
                        now);
            });
        } catch (WorkflowConflictException exception) {
            throw exception;
        } catch (JdbiException exception) {
            throw wrap(exception);
        }
    }

    @Override
    public Optional<WorkflowRecord> findWorkflow(String workspaceId, String workflowId)
            throws IOException {
        try {
            return workflowDao.findOne(new WorkflowKey(workspaceId, workflowId));
        } catch (JdbiException exception) {
            throw wrap(exception);
        }
    }

    @Override
    public List<WorkflowRecord> listWorkflows(String workspaceId) throws IOException {
        try {
            return workflowDao.listByWorkspace(workspaceId);
        } catch (JdbiException exception) {
            throw wrap(exception);
        }
    }

    @Override
    public Optional<WorkflowRevisionRecord> findRevision(
            String workspaceId, String workflowId, int revision) throws IOException {
        try {
            return workflowRevisionDao.findOne(
                    new WorkflowRevisionKey(workspaceId, workflowId, revision));
        } catch (JdbiException exception) {
            throw wrap(exception);
        }
    }

    @Override
    public List<WorkflowRevisionRecord> listRevisions(
            String workspaceId, String workflowId, int limit) throws IOException {
        try {
            return workflowRevisionDao.list(workspaceId, workflowId, limit);
        } catch (JdbiException exception) {
            throw wrap(exception);
        }
    }

    @Override
    public void close() throws IOException {
        if (closeable == null) {
            // JDBI holds no connection of its own; each call opens and closes one.
            return;
        }
        try {
            closeable.close();
        } catch (Exception exception) {
            throw new IOException(
                    "Cannot close the run store: " + exception.getMessage(), exception);
        }
    }

    private static Map<String, List<String>> needsByTask(List<TaskEdgeRecord> edges) {
        var needs = new HashMap<String, List<String>>();
        for (var edge : edges) {
            needs.computeIfAbsent(edge.dependentName(), name -> new ArrayList<>())
                    .add(edge.prerequisiteName());
        }
        return needs;
    }

    private static TaskRecord withNeeds(TaskRecord task, List<String> needs) {
        return new TaskRecord(
                task.runId(),
                task.name(),
                task.taskId(),
                task.seq(),
                task.fingerprint(),
                task.state(),
                task.exitCode(),
                task.error(),
                task.errorKind(),
                task.startedAt(),
                task.finishedAt(),
                task.logPath(),
                task.reusedFrom(),
                task.attempts(),
                task.inputDigest(),
                task.action(),
                task.displayName(),
                task.outcome(),
                task.skipReason(),
                task.resultJson(),
                needs);
    }

    private static IOException wrap(JdbiException exception) {
        return new IOException("Run store failure: " + exception.getMessage(), exception);
    }
}
