package io.github.devpulse.cli;

import io.github.devpulse.execution.PlanManifest;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Turns the {@code [WORKFLOW]} argument into a file.
 *
 * <p>An argument with a path separator or a {@code .yaml}/{@code .yml} suffix is a path; anything
 * else is an id looked up in the project and user workflow directories, in that order.
 */
final class WorkflowFiles {
    private WorkflowFiles() {}

    /** The workflow directory, resolved against the workspace directory. */
    static Path directory(Path workspace, Path configured) {
        return configured.isAbsolute() ? configured : workspace.resolve(configured);
    }

    static Path userDirectory() {
        return Path.of(System.getProperty("user.home"), ".devpulse", "workflows")
                .toAbsolutePath()
                .normalize();
    }

    static Path resolve(Path workspace, Path configured, String argument) throws IOException {
        var root = workspace.toAbsolutePath().normalize();
        var project = directory(root, configured).toAbsolutePath().normalize();
        if (argument == null || argument.isBlank()) {
            throw new IOException(
                    "No workflow given. Available: "
                            + String.join(", ", available(root, configured)));
        }
        var lower = argument.toLowerCase(Locale.ROOT);
        var looksLikePath =
                argument.indexOf('/') >= 0
                        || argument.indexOf('\\') >= 0
                        || lower.endsWith(".yaml")
                        || lower.endsWith(".yml");
        if (looksLikePath) {
            var file = root.resolve(argument).normalize();
            if (Files.isRegularFile(file)) {
                return file;
            }
            throw new IOException("Workflow not found: " + file);
        }
        var file = project.resolve(argument + ".yaml");
        if (Files.isRegularFile(file)) {
            return file;
        }
        file = userDirectory().resolve(argument + ".yaml");
        if (!Files.isRegularFile(file)) {
            throw new IOException(
                    "Workflow not found: "
                            + argument
                            + ". Available: "
                            + String.join(", ", available(root, configured)));
        }
        return file;
    }

    static String source(Path workspace, Path file) {
        var parent = file.toAbsolutePath().normalize().getParent();
        if (userDirectory().equals(parent)) {
            return "user";
        }
        if (workspace.toAbsolutePath().normalize().resolve(".workflow").equals(parent)) {
            return "project";
        }
        return "path";
    }

    static Path recorded(Path workspace, PlanManifest manifest) throws IOException {
        if (manifest.workflow() == null
                || manifest.workflow().path() == null
                || manifest.workflow().path().isBlank()) {
            throw new IOException("Run plan manifest does not record a workflow path.");
        }
        return workspace
                .toAbsolutePath()
                .normalize()
                .resolve(manifest.workflow().path())
                .normalize();
    }

    static List<String> available(Path workspace, Path configured) throws IOException {
        var ids = new ArrayList<String>();
        addAvailable(ids, directory(workspace, configured), "project");
        addAvailable(ids, userDirectory(), "user");
        return List.copyOf(ids);
    }

    private static void addAvailable(List<String> ids, Path directory, String source)
            throws IOException {
        if (!Files.isDirectory(directory)) {
            return;
        }
        try (var entries = Files.list(directory)) {
            entries.filter(Files::isRegularFile)
                    .map(path -> path.getFileName().toString())
                    .filter(name -> name.endsWith(".yaml"))
                    .map(name -> name.substring(0, name.lastIndexOf('.')))
                    .sorted()
                    .map(name -> name + " (" + source + ")")
                    .forEach(ids::add);
        }
    }
}
