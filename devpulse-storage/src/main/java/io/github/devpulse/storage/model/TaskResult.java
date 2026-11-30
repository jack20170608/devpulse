package io.github.devpulse.storage.model;

import java.time.Instant;

/**
 * A completed node result, keyed by workspace, task name and execution fingerprint.
 *
 * <p>This is the reuse index. The workspace is part of the key because the same task name and
 * fingerprint mean different things in different workspaces.
 */
public record TaskResult(
        String workspaceId, String name, String fingerprint, String runId, Instant finishedAt) {}
