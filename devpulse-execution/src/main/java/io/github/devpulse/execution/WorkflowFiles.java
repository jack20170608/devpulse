package io.github.devpulse.execution;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Resolves a workflow independently of the directory in which it will execute. */
public final class WorkflowFiles {
    private WorkflowFiles() {}

    public static Path userDirectory() {
        return Path.of(System.getProperty("user.home"), ".devpulse", "workflows")
                .toAbsolutePath()
                .normalize();
    }

    public static Path resolve(Path workspace, String source, String name) throws IOException {
        if (name == null || name.isBlank()) {
            throw new IOException("Workflow name is required.");
        }
        var root = workspace.toAbsolutePath().normalize();
        var kind = source == null ? "auto" : source;
        if (kind.equals("path")) {
            var file = root.resolve(name).normalize();
            if (Files.isRegularFile(file)) {
                return file;
            }
            throw new IOException("Workflow not found: " + file);
        }
        if (!kind.equals("auto") && !kind.equals("project") && !kind.equals("user")) {
            throw new IOException("Unknown workflow source: " + kind);
        }
        var project = target(root, "project", name);
        var user = target(root, "user", name);
        if (!kind.equals("user") && Files.isRegularFile(project)) {
            return project;
        }
        if (!kind.equals("project") && Files.isRegularFile(user)) {
            return user;
        }
        throw new IOException("Workflow not found: " + name + " (" + kind + ")");
    }

    public static Path target(Path workspace, String source, String name) throws IOException {
        if (name == null
                || name.isBlank()
                || name.equals(".")
                || name.equals("..")
                || name.contains("/")
                || name.contains("\\")) {
            throw new IOException("Invalid workflow name: " + name);
        }
        return switch (source) {
            case "project" ->
                    workspace
                            .toAbsolutePath()
                            .normalize()
                            .resolve(".workflow")
                            .resolve(name + ".yaml");
            case "user" -> userDirectory().resolve(name + ".yaml");
            default -> throw new IOException("Expected project or user workflow source.");
        };
    }

    public static String source(Path workspace, Path file) {
        var parent = file.toAbsolutePath().normalize().getParent();
        if (workspace.toAbsolutePath().normalize().resolve(".workflow").equals(parent)) {
            return "project";
        }
        if (userDirectory().equals(parent)) {
            return "user";
        }
        return "path";
    }
}
