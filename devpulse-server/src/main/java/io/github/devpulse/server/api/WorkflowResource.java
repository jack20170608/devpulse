package io.github.devpulse.server.api;

import com.typesafe.config.ConfigException;
import io.github.devpulse.execution.WorkflowFiles;
import io.github.devpulse.execution.workflow.WorkflowConfiguration;
import io.github.devpulse.server.http.ApiException;
import io.github.devpulse.storage.jdbi.ContentHash;
import io.muserver.rest.Description;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFileAttributeView;
import java.util.ArrayList;

/**
 * Browses and edits the workflow files themselves; run snapshots are stored separately.
 *
 * <p>{@code If-Match} serializes writes made through this API, not edits made by an external
 * editor: the ETag check and the atomic move cannot lock a file another process is saving.
 */
@Path("/api/workflows")
@Produces(MediaType.APPLICATION_JSON)
@Description("Project and user workflow files.")
public final class WorkflowResource {
    @GET
    public WorkflowDto.ListEnvelope list(
            @QueryParam("workspace") String workspace, @QueryParam("source") String source) {
        var kind = source == null ? "auto" : source;
        if (!kind.equals("auto") && !kind.equals("project") && !kind.equals("user")) {
            throw new ApiException(400, "USAGE", "Unknown workflow source.");
        }
        var root = workspace(workspace, !kind.equals("user"));
        var result = new ArrayList<WorkflowDto.Summary>();
        if (kind.equals("auto") || kind.equals("project")) {
            collect(result, root.resolve(".workflow"), "project");
        }
        if (kind.equals("auto") || kind.equals("user")) {
            collect(result, WorkflowFiles.userDirectory(), "user");
        }
        return new WorkflowDto.ListEnvelope(
                "workflows",
                workspace == null || workspace.isBlank() ? null : root.toString(),
                result);
    }

    @GET
    @Path("/{id}")
    public Response get(
            @PathParam("id") String id,
            @QueryParam("workspace") String workspace,
            @QueryParam("source") String source,
            @QueryParam("revision") String revision,
            @QueryParam("preview") boolean includePreview) {
        if (revision != null) {
            throw new ApiException(400, "USAGE", "Workflow revisions are no longer supported.");
        }
        var kind = source == null ? "auto" : source;
        if (!kind.equals("auto") && !kind.equals("project") && !kind.equals("user")) {
            throw new ApiException(400, "USAGE", "Unknown workflow source.");
        }
        var root = workspace(workspace, !kind.equals("user"));
        java.nio.file.Path file;
        try {
            file = WorkflowFiles.resolve(root, kind, id);
        } catch (IOException | IllegalArgumentException exception) {
            throw new ApiException(404, "TARGET_INVALID", exception.getMessage());
        }
        return response(root, file, includePreview);
    }

    @PUT
    @Path("/{id}")
    @Consumes(MediaType.APPLICATION_JSON)
    public synchronized Response put(
            @PathParam("id") String id,
            @QueryParam("workspace") String workspace,
            @QueryParam("source") String source,
            @HeaderParam("If-Match") String ifMatch,
            @HeaderParam("If-None-Match") String ifNoneMatch,
            WorkflowDto.PutRequest body) {
        if (!"project".equals(source) && !"user".equals(source)) {
            throw new ApiException(400, "USAGE", "source must be project or user.");
        }
        if (body == null || body.content() == null) {
            throw new ApiException(400, "USAGE", "Workflow content is required.");
        }
        if (ifMatch == null && ifNoneMatch == null) {
            throw new ApiException(428, "PRECONDITION_REQUIRED", "A precondition is required.");
        }
        if (ifMatch != null && ifNoneMatch != null
                || ifNoneMatch != null && !ifNoneMatch.trim().equals("*")) {
            throw new ApiException(400, "USAGE", "Invalid workflow precondition.");
        }
        var root = workspace(workspace, source.equals("project"));
        try {
            var file = WorkflowFiles.target(root, source, id);
            if (Files.isSymbolicLink(file)) {
                throw new ApiException(409, "TARGET_INVALID", "Cannot replace a symbolic link.");
            }
            var exists = Files.exists(file);
            String current = exists ? Files.readString(file, StandardCharsets.UTF_8) : null;
            var tag = current == null ? null : etag(current);
            if (ifNoneMatch != null && exists
                    || ifMatch != null && (!exists || !matches(ifMatch, tag))) {
                throw new ApiException(
                        412,
                        "PRECONDITION_FAILED",
                        "Workflow changed.",
                        null,
                        current == null ? null : ContentHash.sha256(current),
                        tag);
            }
            WorkflowConfiguration.load(root, file, body.content()).plan();
            Files.createDirectories(file.getParent());
            if (!exists) {
                Files.writeString(
                        file,
                        body.content(),
                        StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE_NEW);
            } else {
                var temporary = Files.createTempFile(file.getParent(), ".devpulse-", ".tmp");
                try {
                    Files.writeString(temporary, body.content(), StandardCharsets.UTF_8);
                    var permissions =
                            Files.getFileAttributeView(file, PosixFileAttributeView.class);
                    if (permissions != null) {
                        Files.setPosixFilePermissions(
                                temporary, permissions.readAttributes().permissions());
                    }
                    Files.move(
                            temporary,
                            file,
                            StandardCopyOption.ATOMIC_MOVE,
                            StandardCopyOption.REPLACE_EXISTING);
                } finally {
                    Files.deleteIfExists(temporary);
                }
            }
            return response(root, file, false);
        } catch (ConfigException exception) {
            throw new ApiException(422, "CONFIG_INVALID", exception.getMessage());
        } catch (FileAlreadyExistsException exception) {
            throw new ApiException(412, "PRECONDITION_FAILED", "Workflow already exists.");
        } catch (IOException | IllegalArgumentException exception) {
            throw new ApiException(422, "CONFIG_INVALID", exception.getMessage());
        }
    }

    private static void collect(
            ArrayList<WorkflowDto.Summary> output, java.nio.file.Path directory, String source) {
        if (!Files.isDirectory(directory)) {
            return;
        }
        try (var files = Files.list(directory)) {
            files.filter(Files::isRegularFile)
                    .filter(file -> file.getFileName().toString().endsWith(".yaml"))
                    .sorted()
                    .forEach(file ->
                            output.add(
                                    new WorkflowDto.Summary(
                                            WorkflowConfiguration.id(file),
                                            source,
                                            file.toString())));
        } catch (IOException exception) {
            throw new ApiException(500, "INFRASTRUCTURE", exception.getMessage());
        }
    }

    private static Response response(
            java.nio.file.Path root, java.nio.file.Path file, boolean includePreview) {
        try {
            var content = Files.readString(file, StandardCharsets.UTF_8);
            var detail =
                    new WorkflowDto.Detail(
                            WorkflowConfiguration.id(file),
                            WorkflowFiles.source(root, file),
                            file.toString(),
                            ContentHash.sha256(content),
                            content);
            return Response.ok(
                            new WorkflowDto.Envelope(
                                    "workflow",
                                    detail,
                                    includePreview ? preview(root, file, content) : null))
                    .header("ETag", etag(content))
                    .build();
        } catch (IOException exception) {
            throw new ApiException(500, "INFRASTRUCTURE", exception.getMessage());
        }
    }

    private static WorkflowDto.Preview preview(
            java.nio.file.Path root, java.nio.file.Path file, String content) {
        try {
            var tasks =
                    WorkflowConfiguration.load(root, file, content).plan().tasks().stream()
                            .map(task ->
                                    new WorkflowDto.Task(
                                            task.id(),
                                            task.name().source(),
                                            task.action().key(),
                                            task.needs()))
                            .toList();
            return new WorkflowDto.Preview(tasks, null);
        } catch (ConfigException | IOException | IllegalArgumentException exception) {
            return new WorkflowDto.Preview(null, exception.getMessage());
        }
    }

    private static boolean matches(String value, String tag) {
        for (var candidate : value.split(",")) {
            if (candidate.trim().equals("*") || candidate.trim().equals(tag)) {
                return true;
            }
        }
        return false;
    }

    private static String etag(String content) {
        return "\"" + ContentHash.sha256(content) + "\"";
    }

    private static java.nio.file.Path workspace(String value, boolean required) {
        if (value == null || value.isBlank()) {
            if (required) {
                throw new ApiException(400, "USAGE", "An absolute workspace path is required.");
            }
            return java.nio.file.Path.of(System.getProperty("user.home"))
                    .toAbsolutePath()
                    .normalize();
        }
        try {
            var root = java.nio.file.Path.of(value);
            if (!root.isAbsolute()) {
                throw new ApiException(400, "USAGE", "Workspace path must be absolute.");
            }
            root = root.toRealPath();
            if (!Files.isDirectory(root)) {
                throw new ApiException(404, "TARGET_INVALID", "Workspace is not a directory.");
            }
            return root;
        } catch (IOException exception) {
            throw new ApiException(404, "TARGET_INVALID", exception.getMessage());
        } catch (IllegalArgumentException exception) {
            throw new ApiException(400, "USAGE", exception.getMessage());
        }
    }
}
