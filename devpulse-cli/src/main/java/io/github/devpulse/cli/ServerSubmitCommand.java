package io.github.devpulse.cli;

import io.github.devpulse.server.api.RunResource;
import io.github.devpulse.server.config.ServerPaths;
import io.github.devpulse.server.json.Json;
import io.github.devpulse.server.state.ServerState;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;
import tools.jackson.core.JacksonException;

@Command(
        name = "submit",
        mixinStandardHelpOptions = true,
        versionProvider = VersionProvider.class,
        description = "Submit a workflow to the local server.")
public final class ServerSubmitCommand implements Callable<Integer> {
    @Spec private CommandSpec spec;

    @Parameters(index = "0", arity = "0..1", defaultValue = "dev")
    private String workflow;

    @Option(names = "--directory", defaultValue = ".")
    private Path directory;

    @Option(names = "--jobs")
    private Integer jobs;

    @Option(names = "--bash")
    private Path bash;

    @Option(names = "--port", description = "Server port; defaults to the recorded server.")
    private Integer port;

    @Override
    public Integer call() {
        try {
            var root = directory.toAbsolutePath().normalize();
            var file = WorkflowFiles.resolve(root, Path.of(".workflow"), workflow);
            int serverPort;
            if (port != null) {
                serverPort = port;
            } else {
                var state = ServerState.read(ServerPaths.defaults().state());
                if (state.isEmpty()) {
                    spec.commandLine().getErr().println("No server recorded; start it first.");
                    return ExitCodes.INFRASTRUCTURE;
                }
                serverPort = state.get().port();
            }
            if (serverPort < 1 || serverPort > 65535) {
                spec.commandLine().getErr().println("Invalid server port.");
                return ExitCodes.USAGE;
            }
            var payload =
                    new RunResource.Submit(
                            root.toString(),
                            file.toString(),
                            jobs,
                            bash == null ? null : bash.toAbsolutePath().normalize().toString());
            var request =
                    HttpRequest.newBuilder(
                                    URI.create("http://127.0.0.1:" + serverPort + "/api/runs"))
                            .timeout(Duration.ofSeconds(30))
                            .header("X-Devpulse-Client", "devpulse-cli")
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString(Json.toJson(payload)))
                            .build();
            var response =
                    HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 202) {
                spec.commandLine().getErr().println("Server refused the run: " + response.body());
                return ExitCodes.INFRASTRUCTURE;
            }
            var result = Json.fromJson(response.body(), RunResource.Submitted.class);
            if (result == null || result.runId() == null || result.runId().isBlank()) {
                spec.commandLine().getErr().println("Server returned no run ID.");
                return ExitCodes.INFRASTRUCTURE;
            }
            spec.commandLine()
                    .getErr()
                    .println("Workflow: " + file + " (" + WorkflowFiles.source(root, file) + ")");
            spec.commandLine().getOut().println("Run ID: " + result.runId());
            return ExitCodes.OK;
        } catch (IOException exception) {
            spec.commandLine()
                    .getErr()
                    .println(
                            "Submission failed or its response was lost; the run may have started: "
                                    + exception.getMessage());
            return ExitCodes.INFRASTRUCTURE;
        } catch (IllegalArgumentException | JacksonException exception) {
            spec.commandLine().getErr().println("Cannot submit run: " + exception.getMessage());
            return ExitCodes.INFRASTRUCTURE;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return ExitCodes.INTERRUPTED;
        }
    }
}
