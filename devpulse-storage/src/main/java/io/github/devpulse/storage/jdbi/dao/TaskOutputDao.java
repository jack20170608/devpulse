package io.github.devpulse.storage.jdbi.dao;

import java.util.LinkedHashMap;
import java.util.Map;
import org.jdbi.v3.core.Jdbi;

/** DAO for the {@code task_output} table: the declared outputs a task produced in one run. */
public final class TaskOutputDao {
    private final Jdbi jdbi;

    public TaskOutputDao(Jdbi jdbi) {
        this.jdbi = jdbi;
    }

    /** Replace a task's outputs in one transaction, so a reader never sees a partial set. */
    public void replace(String runId, String name, Map<String, String> outputs) {
        jdbi.useTransaction(handle -> {
            handle.createUpdate("DELETE FROM task_output WHERE run_id = :runId AND name = :name")
                    .bind("runId", runId)
                    .bind("name", name)
                    .execute();
            for (var output : outputs.entrySet()) {
                handle.createUpdate(
                                "INSERT INTO task_output (run_id, name, output_key, output_value) "
                                        + "VALUES (:runId, :name, :key, :value)")
                        .bind("runId", runId)
                        .bind("name", name)
                        .bind("key", output.getKey())
                        .bind("value", output.getValue())
                        .execute();
            }
        });
    }

    /** Outputs of every task in a run, by task name and then by key in key order. */
    public Map<String, Map<String, String>> byRun(String runId) {
        return jdbi.withHandle(handle -> {
            var result = new LinkedHashMap<String, Map<String, String>>();
            handle.createQuery(
                            "SELECT name, output_key, output_value FROM task_output "
                                    + "WHERE run_id = :runId ORDER BY name, output_key")
                    .bind("runId", runId)
                    .map((row, context) -> {
                        result.computeIfAbsent(row.getString("name"), name -> new LinkedHashMap<>())
                                .put(row.getString("output_key"), row.getString("output_value"));
                        return null;
                    })
                    .list();
            return result;
        });
    }
}
