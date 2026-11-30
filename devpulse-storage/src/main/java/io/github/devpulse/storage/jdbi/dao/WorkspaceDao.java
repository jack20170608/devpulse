package io.github.devpulse.storage.jdbi.dao;

import io.github.devpulse.storage.jdbi.Bindings;
import io.github.devpulse.storage.model.WorkspaceRecord;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;
import org.jdbi.v3.core.Jdbi;

/**
 * DAO for the {@code workspace} table.
 *
 * <p>Not a {@code BaseDao}: a workspace has no generated key and no generic CRUD need, so the two
 * statements it requires are written out.
 */
public final class WorkspaceDao {

    private static final String UPSERT =
            """
            MERGE INTO workspace (id, path, name, created_at, last_seen_at)
            KEY (id)
            VALUES (:id, :path, :name, :createdAt, :lastSeenAt)
            """;

    private final Jdbi jdbi;

    public WorkspaceDao(Jdbi jdbi) {
        this.jdbi = jdbi;
        jdbi.registerRowMapper(WorkspaceRecord.class, (result, context) -> map(result));
    }

    /** Insert the workspace, or refresh the fields a later visit can change. */
    public void upsert(WorkspaceRecord workspace) {
        jdbi.useHandle(handle -> upsert(handle, workspace));
    }

    /** The same upsert inside a caller's transaction. */
    public void upsert(org.jdbi.v3.core.Handle handle, WorkspaceRecord workspace) {
        var update = handle.createUpdate(UPSERT);
        Bindings.text(update, "id", workspace.id());
        Bindings.text(update, "path", workspace.path());
        Bindings.text(update, "name", workspace.name());
        Bindings.instant(update, "createdAt", workspace.createdAt());
        Bindings.instant(update, "lastSeenAt", workspace.lastSeenAt());
        update.execute();
    }

    public Optional<WorkspaceRecord> find(String id) {
        return jdbi.withHandle(handle ->
                handle.createQuery("SELECT * FROM workspace WHERE id = :id")
                        .bind("id", id)
                        .mapTo(WorkspaceRecord.class)
                        .findOne());
    }

    public Optional<WorkspaceRecord> findByPath(String path) {
        return jdbi.withHandle(handle ->
                handle.createQuery("SELECT * FROM workspace WHERE path = :path")
                        .bind("path", path)
                        .mapTo(WorkspaceRecord.class)
                        .findOne());
    }

    private static WorkspaceRecord map(ResultSet result) throws SQLException {
        return new WorkspaceRecord(
                result.getString("id"),
                result.getString("path"),
                result.getString("name"),
                Bindings.instant(result, "created_at"),
                Bindings.instant(result, "last_seen_at"));
    }
}
