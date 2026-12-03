package io.github.devpulse.storage.model;

import java.time.Instant;

/**
 * A completed node result, keyed by workspace, task name, execution fingerprint and input digest.
 *
 * <p>This is the reuse index. The workspace is part of the key because the same task name and
 * fingerprint mean different things in different workspaces. The input digest separates results
 * produced from different upstream outputs; it is the empty string for a node without inputs.
 */
public record TaskResult(
        String workspaceId,
        String name,
        String fingerprint,
        String inputDigest,
        String runId,
        Instant finishedAt) {}
