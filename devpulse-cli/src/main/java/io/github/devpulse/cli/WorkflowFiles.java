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
    private static final Path PROJECT_DIRECTORY = Path.of(".workflow");

    enum Source {
        auto,
        project,
        user,
        path
    }

    private WorkflowFiles() {}

    /** The workflow directory, resolved against the workspace directory. */
    static Path directory(Path workspace, Path configured) {
        return configured.isAbsolute() ? configured : workspace.resolve(configured);
    }

    static Path userDirectory() {
        return io.github.devpulse.execution.WorkflowFiles.userDirectory();
    }

    static Path resolve(Path workspace, Path configured, String argument) throws IOException {
        var root = workspace.toAbsolutePath().normalize();
        var project = directory(root, configured).toAbsolutePath().normalize();
        if (project.equals(root.resolve(PROJECT_DIRECTORY))) {
            return resolve(root, Source.auto, argument);
        }
        if (argument == null || argument.isBlank()) {
            throw new IOException(
                    "No workflow given. Available: "
                            + String.join(", ", available(root, configured)));
        }
        if (looksLikePath(argument)) {
            return resolve(root, Source.path, argument);
        }
        try {
            var file = project.resolve(argument + ".yaml");
            if (Files.isRegularFile(file)) {
                return file;
            }
            return resolve(root, Source.user, argument);
        } catch (IOException exception) {
            throw new IOException(
                    "Workflow not found: "
                            + argument
                            + ". Available: "
                            + String.join(", ", available(root, configured)),
                    exception);
        }
    }

    static Path resolve(Path workspace, Source source, String argument) throws IOException {
        if (source == Source.auto) {
            if (argument == null || argument.isBlank()) {
                throw new IOException(
                        "No workflow given. Available: "
                                + String.join(", ", available(workspace, source)));
            }
            if (looksLikePath(argument)) {
                return resolve(workspace, Source.path, argument);
            }
            try {
                return io.github.devpulse.execution.WorkflowFiles.resolve(
                        workspace, source.name(), argument);
            } catch (IOException exception) {
                throw new IOException(
                        exception.getMessage()
                                + ". Available: "
                                + String.join(", ", available(workspace, source)),
                        exception);
            }
        }
        return io.github.devpulse.execution.WorkflowFiles.resolve(
                workspace, source.name(), argument);
    }

    static Path target(Path workspace, Source source, String name) throws IOException {
        return io.github.devpulse.execution.WorkflowFiles.target(workspace, source.name(), name);
    }

    private static boolean looksLikePath(String argument) {
        var lower = argument.toLowerCase(Locale.ROOT);
        return argument.indexOf('/') >= 0
                || argument.indexOf('\\') >= 0
                || lower.endsWith(".yaml")
                || lower.endsWith(".yml");
    }

    static String source(Path workspace, Path file) {
        return io.github.devpulse.execution.WorkflowFiles.source(workspace, file);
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

    static List<String> available(Path workspace, Source source) throws IOException {
        var ids = new ArrayList<String>();
        if (source == Source.auto || source == Source.project) {
            addAvailable(ids, workspace.resolve(PROJECT_DIRECTORY), "project");
        }
        if (source == Source.auto || source == Source.user) {
            addAvailable(ids, userDirectory(), "user");
        }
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
