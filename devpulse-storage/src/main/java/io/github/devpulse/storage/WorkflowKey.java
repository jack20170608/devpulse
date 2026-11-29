package io.github.devpulse.storage;

/** A workflow is identified by its workspace and its file stem. */
public record WorkflowKey(String workspaceId, String workflowId) {}
