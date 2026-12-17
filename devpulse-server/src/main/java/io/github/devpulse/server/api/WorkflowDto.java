package io.github.devpulse.server.api;

import java.util.List;

public final class WorkflowDto {
    private WorkflowDto() {}

    public record Summary(String id, String source, String path) {}

    public record Detail(String id, String source, String path, String hash, String content) {}

    public record ListEnvelope(String view, String workspace, List<Summary> workflows) {}

    public record Task(String name, String displayName, String action, List<String> needs) {}

    public record Preview(List<Task> tasks, String error) {}

    public record Envelope(String view, Detail workflow, Preview preview) {}

    public record PutRequest(String content) {}
}
