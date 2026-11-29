package io.github.devpulse.storage;

/** Key of one reuse-index entry. */
public record TaskResultKey(String workspaceId, String name, String fingerprint) {}
