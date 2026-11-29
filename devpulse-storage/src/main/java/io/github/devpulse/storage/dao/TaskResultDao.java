package io.github.devpulse.storage.dao;

import io.github.devpulse.storage.TaskResult;
import io.github.devpulse.storage.TaskResultKey;
import io.github.devpulse.storage.jdbi.Bindings;
import io.github.devpulse.storage.jdbi.TableDescription;
import io.github.devpulse.storage.jdbi.dao.BaseDaoJdbiImpl;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import org.jdbi.v3.core.Jdbi;

/**
 * DAO for the {@code task_result} table, the cross-run reuse index.
 *
 * <p>The key includes the workspace: the same task name and fingerprint mean different things in
 * different workspaces, so reuse must never cross that boundary.
 */
public final class TaskResultDao extends BaseDaoJdbiImpl<TaskResult, TaskResultKey> {

    private static final String MERGE =
            """
            MERGE INTO task_result (workspace_id, name, fingerprint, run_id, finished_at)
            KEY (workspace_id, name, fingerprint)
            VALUES (:workspaceId, :name, :fingerprint, :runId, :finishedAt)
            """;

    private static final String SELECT_KEY =
            """
            SELECT * FROM task_result
            WHERE workspace_id = :workspaceId AND name = :name AND fingerprint = :fingerprint
            """;

    public TaskResultDao(Jdbi jdbi) {
        super(
                description(),
                jdbi,
                result ->
                        new TaskResultKey(
                                result.workspaceId(), result.name(), result.fingerprint()));
    }

    private static TableDescription description() {
        return TableDescription.builder()
                .withName("task_result")
                .withEntityClass(TaskResult.class)
                .withIdFields(List.of("workspaceId", "name", "fingerprint"))
                .build();
    }

    /** Publish a finished result, replacing the entry for the same key. */
    public void merge(TaskResult result) {
        jdbi.useHandle(handle -> {
            var update = handle.createUpdate(MERGE);
            Bindings.text(update, "workspaceId", result.workspaceId());
            Bindings.text(update, "name", result.name());
            Bindings.text(update, "fingerprint", result.fingerprint());
            Bindings.text(update, "runId", result.runId());
            Bindings.instant(update, "finishedAt", result.finishedAt());
            update.execute();
        });
    }

    /** The recorded success for this key, if any. */
    public Optional<TaskResult> successful(String workspaceId, String name, String fingerprint) {
        return jdbi.withHandle(handle ->
                handle.createQuery(SELECT_KEY)
                        .bind("workspaceId", workspaceId)
                        .bind("name", name)
                        .bind("fingerprint", fingerprint)
                        .mapTo(TaskResult.class)
                        .findOne());
    }

    @Override
    protected void registerRowMappers(Jdbi jdbi) {
        jdbi.registerRowMapper(TaskResult.class, (result, context) -> map(result));
    }

    private static TaskResult map(ResultSet result) throws SQLException {
        return new TaskResult(
                result.getString("workspace_id"),
                result.getString("name"),
                result.getString("fingerprint"),
                result.getString("run_id"),
                Bindings.instant(result, "finished_at"));
    }
}
