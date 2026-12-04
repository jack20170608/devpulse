package io.github.devpulse.cli;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.server.ServerBootstrap;
import io.github.devpulse.server.ServerContext;
import io.github.devpulse.server.config.ServerSettings;
import io.github.devpulse.server.json.Json;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

class DetachedRunSubmissionTest {
    @Test
    void submitsAWorkflowToTheServer(@TempDir Path directory) throws Exception {
        var workflows = Files.createDirectory(directory.resolve(".workflow"));
        Files.writeString(
                workflows.resolve("dev.yaml"),
                """
                name: Build
                tasks:
                  - id: build
                    spec:
                      run: "echo submitted"
                """);
        var settings =
                new ServerSettings("127.0.0.1", 0, directory.resolve("server.json"), directory);
        try (var running = ServerBootstrap.start(ServerContext.open(settings))) {
            var output = new StringWriter();
            var errors = new StringWriter();
            var command = new CommandLine(new RunStartCommand(running.port()));
            command.setOut(new PrintWriter(output, true));
            command.setErr(new PrintWriter(errors, true));
            assertThat(command.execute("--workspace", directory.toString(), "--detach", "dev"))
                    .as(errors.toString())
                    .isEqualTo(0);
            var id = output.toString().strip();
            assertThat(id).isNotBlank();
            var request =
                    HttpRequest.newBuilder(
                                    URI.create("http://127.0.0.1:" + running.port() + "/api/runs"))
                            .header("X-Devpulse-Client", "test")
                            .GET()
                            .build();
            var response =
                    HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
            assertThat(Json.parse(response.body()).get("runs").toString()).contains(id);
        }
    }

    @Test
    void failsIfTheWorkflowIsMissing(@TempDir Path directory) {
        var errors = new StringWriter();
        var command = new CommandLine(new RunStartCommand(1));
        command.setErr(new PrintWriter(errors, true));
        assertThat(command.execute("--workspace", directory.toString(), "--detach", "missing"))
                .isEqualTo(ExitCodes.CONFIG_INVALID);
        assertThat(errors.toString()).contains("Workflow not found");
    }
}
