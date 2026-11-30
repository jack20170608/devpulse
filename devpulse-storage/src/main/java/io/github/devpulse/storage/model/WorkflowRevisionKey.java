package io.github.devpulse.storage.model;

/** One immutable version of a workflow, kept so a run can name the revision it executed. */
public record WorkflowRevisionKey(String workspaceId, String workflowId, int revision) {}
