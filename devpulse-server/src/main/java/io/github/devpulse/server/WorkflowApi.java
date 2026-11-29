package io.github.devpulse.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.devpulse.storage.JdbiRunStore;
import io.github.devpulse.storage.ProjectRecord;
import io.github.devpulse.storage.WorkflowConflictException;
import io.github.devpulse.storage.WorkflowRecord;
import io.github.devpulse.storage.WorkflowRevisionRecord;
import io.muserver.MuRequest;
import io.muserver.MuResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * The workflow registry endpoints: list, read a head or a revision, push a revision, list history.
 *
 * <p>A failure that has a defined HTTP answer is raised as {@link ApiError}; the routing layer
 * renders it as the standard error envelope. Handlers therefore read top to bottom without an error
 * branch after every lookup.
 */
final class WorkflowApi {
    private static final int DEFAULT_REVISIONS = 20;
    private static final int MAX_REVISIONS = 100;

    private final JdbiRunStore store;

    WorkflowApi(JdbiRunStore store) {
        this.store = store;
    }

    void list(MuRequest request, MuResponse response, Map<String, String> params)
            throws IOException {
        var project = project(request);
        var workflows = new JsonArray();
        for (var workflow : store.listWorkflows(project.id())) {
            workflows.add(summary(workflow));
        }
        var root = new JsonObject();
        root.addProperty("view", "workflows");
        root.add("project", projectJson(project));
        root.add("workflows", workflows);
        ApiJson.write(response, 200, root);
    }

    void get(MuRequest request, MuResponse response, Map<String, String> params)
            throws IOException {
        var project = project(request);
        var id = params.get("id");
        var revision = request.query().get("revision");
        if (revision != null && !revision.isBlank()) {
            int number;
            try {
                number = Integer.parseInt(revision);
            } catch (NumberFormatException exception) {
                throw new ApiError(400, "USAGE", "revision must be an integer.");
            }
            var found = store.findRevision(project.id(), id, number);
            if (found.isEmpty()) {
                throw new ApiError(404, "TARGET_INVALID", "No revision " + revision + " of " + id);
            }
            respond(response, project, revisionDetail(found.get()));
            return;
        }
        var head = store.findWorkflow(project.id(), id);
        if (head.isEmpty()) {
            throw new ApiError(404, "TARGET_INVALID", "Workflow not found: " + id);
        }
        respond(response, project, detail(head.get()));
    }

    void push(MuRequest request, MuResponse response, Map<String, String> params)
            throws IOException {
        var body = body(request);
        var projectPath = text(body, "project");
        if (projectPath == null) {
            projectPath = request.query().get("project");
        }
        if (projectPath == null || projectPath.isBlank()) {
            throw new ApiError(400, "USAGE", "project is required.");
        }
        var project = project(projectPath);
        var id = params.get("id");
        try {
            var head =
                    store.push(
                            project,
                            id,
                            text(body, "name"),
                            text(body, "content"),
                            integer(body, "baseRevision"));
            respond(response, project, detail(head));
        } catch (WorkflowConflictException exception) {
            var current = exception.current();
            ApiJson.error(
                    response,
                    409,
                    "WORKFLOW_CONFLICT",
                    exception.getMessage(),
                    error -> {
                        error.addProperty("currentRevision", current.revision());
                        error.addProperty("currentHash", current.contentHash());
                    });
        } catch (IllegalArgumentException exception) {
            throw new ApiError(422, "CONFIG_INVALID", exception.getMessage());
        }
    }

    void revisions(MuRequest request, MuResponse response, Map<String, String> params)
            throws IOException {
        var project = project(request);
        var id = params.get("id");
        var limit = limit(request.query().get("limit"));
        var revisions = new JsonArray();
        for (var revision : store.listRevisions(project.id(), id, limit)) {
            revisions.add(revisionSummary(revision));
        }
        var root = new JsonObject();
        root.addProperty("view", "workflowRevisions");
        root.add("project", projectJson(project));
        root.addProperty("workflowId", id);
        root.add("revisions", revisions);
        ApiJson.write(response, 200, root);
    }

    // --- request parsing ------------------------------------------------------

    private static JsonObject body(MuRequest request) throws IOException {
        try {
            return JsonParser.parseString(request.readBodyAsString()).getAsJsonObject();
        } catch (RuntimeException exception) {
            throw new ApiError(400, "USAGE", "The request body must be one JSON object.");
        }
    }

    private static String text(JsonObject body, String field) {
        return body.has(field) && !body.get(field).isJsonNull()
                ? body.get(field).getAsString()
                : null;
    }

    private static Integer integer(JsonObject body, String field) {
        if (!body.has(field) || body.get(field).isJsonNull()) {
            return null;
        }
        try {
            return body.get(field).getAsInt();
        } catch (RuntimeException exception) {
            throw new ApiError(400, "USAGE", field + " must be an integer.");
        }
    }

    private static int limit(String raw) {
        if (raw == null || raw.isBlank()) {
            return DEFAULT_REVISIONS;
        }
        try {
            return Math.clamp(Integer.parseInt(raw), 1, MAX_REVISIONS);
        } catch (NumberFormatException exception) {
            throw new ApiError(400, "USAGE", "limit must be an integer.");
        }
    }

    private static ProjectRecord project(MuRequest request) {
        var path = request.query().get("project");
        if (path == null || path.isBlank()) {
            throw new ApiError(400, "USAGE", "project is required.");
        }
        return project(path);
    }

    private static ProjectRecord project(String directory) {
        var path = Path.of(directory).toAbsolutePath().normalize();
        if (!Files.isDirectory(path)) {
            throw new ApiError(404, "TARGET_INVALID", "Project directory does not exist: " + path);
        }
        var name = path.getFileName() == null ? path.toString() : path.getFileName().toString();
        var id =
                UUID.nameUUIDFromBytes(path.toString().getBytes(StandardCharsets.UTF_8)).toString();
        var now = Instant.now();
        return new ProjectRecord(id, path.toString(), name, now, now);
    }

    // --- response bodies ------------------------------------------------------

    private static void respond(MuResponse response, ProjectRecord project, JsonObject workflow)
            throws IOException {
        var root = new JsonObject();
        root.addProperty("view", "workflow");
        root.add("project", projectJson(project));
        root.add("workflow", workflow);
        ApiJson.write(response, 200, root);
    }

    private static JsonObject projectJson(ProjectRecord project) {
        var json = new JsonObject();
        json.addProperty("id", project.id());
        json.addProperty("path", project.path());
        json.addProperty("name", project.name());
        return json;
    }

    private static JsonObject summary(WorkflowRecord workflow) {
        var json = new JsonObject();
        json.addProperty("id", workflow.workflowId());
        if (workflow.name() != null) {
            json.addProperty("name", workflow.name());
        }
        json.addProperty("revision", workflow.revision());
        json.addProperty("hash", workflow.contentHash());
        json.addProperty("updatedAt", workflow.updatedAt().toString());
        return json;
    }

    private static JsonObject detail(WorkflowRecord workflow) {
        var json = summary(workflow);
        json.addProperty("createdAt", workflow.createdAt().toString());
        json.addProperty("content", workflow.content());
        return json;
    }

    private static JsonObject revisionSummary(WorkflowRevisionRecord revision) {
        var json = new JsonObject();
        json.addProperty("id", revision.workflowId());
        json.addProperty("revision", revision.revision());
        json.addProperty("hash", revision.contentHash());
        json.addProperty("createdAt", revision.createdAt().toString());
        return json;
    }

    private static JsonObject revisionDetail(WorkflowRevisionRecord revision) {
        var json = revisionSummary(revision);
        json.addProperty("content", revision.content());
        return json;
    }
}
