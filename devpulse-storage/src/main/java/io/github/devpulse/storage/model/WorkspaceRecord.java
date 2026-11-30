package io.github.devpulse.storage.model;

import java.time.Instant;

/**
 * One workspace the central store knows about.
 *
 * <p>The path is the identity anchor: it comes from {@code toRealPath()}, so a symlink or a Windows
 * case variant cannot create a second workspace for the same directory.
 */
public record WorkspaceRecord(
        String id, String path, String name, Instant createdAt, Instant lastSeenAt) {}
