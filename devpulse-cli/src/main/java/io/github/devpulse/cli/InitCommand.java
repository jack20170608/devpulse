package io.github.devpulse.cli;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.ParentCommand;
import picocli.CommandLine.Spec;

@Command(
        name = "create",
        mixinStandardHelpOptions = true,
        versionProvider = VersionProvider.class,
        description = "Write a project or user workflow template.")
public final class InitCommand implements Callable<Integer> {
    private static final String TEMPLATE =
            """
            # 一个文件定义一个 workflow；文件名即 workflow id。
            # One file defines one workflow; the file name is its id.
            name: "%s"

            tasks:
              - id: check
                kind: bash
                spec:
                  run: "echo 'devpulse: replace with a workspace check'"

              - id: build
                kind: bash
                needs: [check]
                spec:
                  run: "echo 'devpulse: replace with a workspace build'"
            """;

    @Spec private CommandSpec spec;

    @ParentCommand private WorkflowCommand command;

    @Parameters(index = "0", paramLabel = "NAME", description = "Workflow name to create.")
    private String workflow;

    @Option(
            names = "--source",
            defaultValue = "project",
            description = "Destination: project (default) or user.")
    private WorkflowFiles.Source source;

    @Option(names = "--force", description = "Overwrite an existing workflow file.")
    private boolean force;

    @Override
    public Integer call() {
        var root = command.workspace();
        var err = spec.commandLine().getErr();
        if (source != WorkflowFiles.Source.project && source != WorkflowFiles.Source.user) {
            err.println("workflow create: source must be project or user.");
            return ExitCodes.USAGE;
        }
        if (!workflow.matches("[a-z][a-z0-9_-]*")) {
            err.println("workflow create: workflow name must match [a-z][a-z0-9_-]*.");
            return ExitCodes.USAGE;
        }
        if (source == WorkflowFiles.Source.project && !Files.isDirectory(root)) {
            err.println("workflow create: workspace directory does not exist: " + root);
            return ExitCodes.TARGET_INVALID;
        }
        try {
            var target = WorkflowFiles.target(root, source, workflow);
            Files.createDirectories(target.getParent());
            if (force
                    && Files.exists(target, LinkOption.NOFOLLOW_LINKS)
                    && !Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) {
                err.println("workflow create: workflow is not a regular file: " + target);
                return ExitCodes.CONFIG_INVALID;
            }
            Files.writeString(
                    target,
                    TEMPLATE.formatted(workflow),
                    StandardCharsets.UTF_8,
                    force ? StandardOpenOption.CREATE : StandardOpenOption.CREATE_NEW,
                    StandardOpenOption.WRITE,
                    StandardOpenOption.TRUNCATE_EXISTING,
                    LinkOption.NOFOLLOW_LINKS);
            spec.commandLine().getOut().println("Created " + target);
            return ExitCodes.OK;
        } catch (FileAlreadyExistsException exception) {
            err.println(
                    "workflow create: file already exists: "
                            + exception.getFile()
                            + ". Use --force to overwrite a workflow.");
            return ExitCodes.CONFIG_INVALID;
        } catch (IOException exception) {
            err.println(
                    "workflow create: could not write " + workflow + ": " + exception.getMessage());
            return ExitCodes.INFRASTRUCTURE;
        }
    }
}
