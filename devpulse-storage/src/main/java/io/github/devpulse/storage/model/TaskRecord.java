package io.github.devpulse.storage.model;

import java.time.Instant;
import java.util.List;

/**
 * One node of a run.
 *
 * <p>The record models the stored row. Dependency edges live in {@code task_edge}, not in a column,
 * so a row read here reports an empty {@code needs} list; the store joins them back in when the
 * graph matters.
 *
 * @param fingerprint the execution fingerprint recorded when the node started
 * @param taskId the opaque per-run node id, used for log files and daemon instance directories; it
 *     is unique within a run but may repeat across runs
 * @param seq this task's position within its run
 * @param errorKind the class of failure, so a process exit code and an adapter exception are
 *     distinguishable without parsing {@code error}
 * @param needs this node's prerequisites, in declaration order; not a column
 * @param reusedFrom the run this result was inherited from, or {@code null} when it ran here
 * @param attempts how many attempts the node took, or {@code null} before it finishes
 * @param inputDigest digest of the resolved inputs the node ran with, or {@code null} without
 *     inputs
 */
public record TaskRecord(
        String runId,
        String name,
        String taskId,
        int seq,
        String fingerprint,
        String state,
        Integer exitCode,
        String error,
        String errorKind,
        Instant startedAt,
        Instant finishedAt,
        String logPath,
        String reusedFrom,
        Integer attempts,
        String inputDigest,
        String action,
        String displayName,
        String outcome,
        String skipReason,
        String resultJson,
        List<String> needs) {
    public TaskRecord {
        needs = List.copyOf(needs);
    }

    public TaskRecord(
            String runId,
            String name,
            String taskId,
            int seq,
            String fingerprint,
            String state,
            Integer exitCode,
            String error,
            String errorKind,
            Instant startedAt,
            Instant finishedAt,
            String logPath,
            String reusedFrom,
            Integer attempts,
            String inputDigest,
            List<String> needs) {
        this(
                runId,
                name,
                taskId,
                seq,
                fingerprint,
                state,
                exitCode,
                error,
                errorKind,
                startedAt,
                finishedAt,
                logPath,
                reusedFrom,
                attempts,
                inputDigest,
                null,
                null,
                null,
                null,
                null,
                needs);
    }
}
