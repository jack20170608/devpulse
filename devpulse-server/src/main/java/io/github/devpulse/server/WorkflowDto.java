package io.github.devpulse.server;

import io.github.devpulse.storage.ProjectRecord;
import io.github.devpulse.storage.WorkflowRecord;
import io.github.devpulse.storage.WorkflowRevisionRecord;
import java.util.List;

/**
 * The workflow HTTP bodies. Record component names are the JSON field names, so the wire contract
 * is visible in one place instead of being assembled field by field.
 */
public final class WorkflowDto {
    private WorkflowDto() {}

    public record Project(String id, String path, String name) {}

    public record Summary(String id, String name, int revision, String hash, String updatedAt) {}

    public record Detail(
            String id,
            String name,
            int revision,
            String hash,
            String updatedAt,
            String createdAt,
            String content) {}

    public record Envelope(String view, Project project, Detail workflow) {}

    public record ListEnvelope(String view, Project project, List<Summary> workflows) {}

    public record Revision(String id, int revision, String hash, String createdAt) {}

    public record RevisionEnvelope(
            String view, Project project, String workflowId, List<Revision> revisions) {}

    /** The push body; a missing {@code project} falls back to the query parameter. */
    public record PushRequest(String project, String content, String name, Integer baseRevision) {}

    static Project project(ProjectRecord project) {
        return new Project(project.id(), project.path(), project.name());
    }

    static Summary summary(WorkflowRecord workflow) {
        return new Summary(
                workflow.workflowId(),
                workflow.name(),
                workflow.revision(),
                workflow.contentHash(),
                workflow.updatedAt().toString());
    }

    static Detail detail(WorkflowRecord workflow) {
        return new Detail(
                workflow.workflowId(),
                workflow.name(),
                workflow.revision(),
                workflow.contentHash(),
                workflow.updatedAt().toString(),
                workflow.createdAt().toString(),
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
                revision.createdAt().toString(),
                revision.content());
    }

    static Revision revision(WorkflowRevisionRecord revision) {
        return new Revision(
                revision.workflowId(),
                revision.revision(),
                revision.contentHash(),
                revision.createdAt().toString());
    }
}
