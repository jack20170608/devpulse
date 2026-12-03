package io.github.devpulse.storage.model;

/** Key of one reuse-index entry. */
public record TaskResultKey(
        String workspaceId, String name, String fingerprint, String inputDigest) {}
