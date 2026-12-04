package io.github.devpulse.cli;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.ParentCommand;
import picocli.CommandLine.ScopeType;
import picocli.CommandLine.Spec;

@Command(
        name = "workflow",
        mixinStandardHelpOptions = true,
        versionProvider = VersionProvider.class,
        description = "Create, browse and validate local workflows.",
        subcommands = {
            InitCommand.class,
            WorkflowCommand.ListWorkflows.class,
            WorkflowCommand.Show.class,
            ReviewCommand.class
        })
public final class WorkflowCommand implements Runnable {
    @Spec private CommandSpec spec;

    @Option(
            names = "--workspace",
            scope = ScopeType.INHERIT,
            defaultValue = ".",
            description = "Workspace directory (default: ${DEFAULT-VALUE}).")
    private Path workspace;

    Path workspace() {
        return workspace.toAbsolutePath().normalize();
    }

    @Override
    public void run() {
        spec.commandLine().usage(spec.commandLine().getOut());
    }

    @Command(
            name = "list",
            mixinStandardHelpOptions = true,
            versionProvider = VersionProvider.class,
            description = "List workflows in the project and user directories.")
    static final class ListWorkflows implements Callable<Integer> {
        @Spec private CommandSpec spec;

        @ParentCommand private WorkflowCommand command;

        @Option(
                names = "--source",
                defaultValue = "auto",
                description = "Sources to list: auto (both), project, or user.")
        private WorkflowFiles.Source source;

        @Override
        public Integer call() {
            if (source == WorkflowFiles.Source.path) {
                spec.commandLine()
                        .getErr()
                        .println("workflow list: source must be auto, project, or user.");
                return ExitCodes.USAGE;
            }
            var workspace = command.workspace();
            if (source != WorkflowFiles.Source.user && !Files.isDirectory(workspace)) {
                spec.commandLine()
                        .getErr()
                        .println("workflow list: workspace is not a directory: " + workspace);
                return ExitCodes.TARGET_INVALID;
            }
            try {
                var ids = WorkflowFiles.available(workspace, source);
                var out = spec.commandLine().getOut();
                ids.forEach(out::println);
                out.flush();
                return ExitCodes.OK;
            } catch (IOException exception) {
                spec.commandLine().getErr().println("workflow list: " + exception.getMessage());
                return ExitCodes.INFRASTRUCTURE;
            }
        }
    }

    @Command(
            name = "show",
            mixinStandardHelpOptions = true,
            versionProvider = VersionProvider.class,
            description = "Print the workflow's YAML without validating it.")
    static final class Show implements Callable<Integer> {
        @Spec private CommandSpec spec;

        @ParentCommand private WorkflowCommand command;

        @Parameters(
                index = "0",
                paramLabel = "WORKFLOW",
                description = "Workflow name or file path.")
        private String workflow;

        @Option(
                names = "--source",
                defaultValue = "auto",
                description = "Workflow source: auto, project, user, or path.")
        private WorkflowFiles.Source source;

        @Override
        public Integer call() {
            try {
                var file = WorkflowFiles.resolve(command.workspace(), source, workflow);
                var out = spec.commandLine().getOut();
                out.print(Files.readString(file));
                out.flush();
                return ExitCodes.OK;
            } catch (IOException | InvalidPathException exception) {
                spec.commandLine().getErr().println("workflow show: " + exception.getMessage());
                return ExitCodes.CONFIG_INVALID;
            }
        }
    }
}
