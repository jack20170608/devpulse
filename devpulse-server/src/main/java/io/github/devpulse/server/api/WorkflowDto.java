package io.github.devpulse.server.api;

import io.github.devpulse.storage.model.WorkflowRecord;
import io.github.devpulse.storage.model.WorkflowRevisionRecord;
import io.github.devpulse.storage.model.WorkspaceRecord;
import java.time.Instant;
import java.util.List;

/**
 * The workflow HTTP bodies. Record component names are the JSON field names, so the wire contract
 * is visible in one place instead of being assembled field by field.
 */
public final class WorkflowDto {
    private WorkflowDto() {}

    public record Workspace(String id, String path, String name) {}

    public record Summary(String id, String name, int revision, String hash, Instant updatedAt) {}

    public record Detail(
            String id,
            String name,
            int revision,
            String hash,
            Instant updatedAt,
            Instant createdAt,
            String content) {}

    public record Envelope(String view, Workspace workspace, Detail workflow) {}

    public record ListEnvelope(String view, Workspace workspace, List<Summary> workflows) {}

    public record Revision(String id, int revision, String hash, Instant createdAt) {}

    public record RevisionEnvelope(
            String view, Workspace workspace, String workflowId, List<Revision> revisions) {}

    /** The push body; a missing {@code workspace} falls back to the query parameter. */
    public record PushRequest(String workspace, String content, String name) {}

    static Workspace workspace(WorkspaceRecord workspace) {
        return new Workspace(workspace.id(), workspace.path(), workspace.name());
    }

    static Summary summary(WorkflowRecord workflow) {
        return new Summary(
                workflow.workflowId(),
                workflow.name(),
                workflow.revision(),
                workflow.contentHash(),
                workflow.updatedAt());
    }

    static Detail detail(WorkflowRecord workflow) {
        return new Detail(
                workflow.workflowId(),
                workflow.name(),
                workflow.revision(),
                workflow.contentHash(),
                workflow.updatedAt(),
                workflow.createdAt(),
                workflow.content());
    }

    /** A revision has no display name or update time; the mapper omits those nulls. */
    static Detail detail(WorkflowRevisionRecord revision) {
        return new Detail(
                revision.workflowId(),
                null,
                revision.revision(),
                revision.contentHash(),
                null,
                revision.createdAt(),
                revision.content());
    }

    static Revision revision(WorkflowRevisionRecord revision) {
        return new Revision(
                revision.workflowId(),
                revision.revision(),
                revision.contentHash(),
                revision.createdAt());
    }
}
