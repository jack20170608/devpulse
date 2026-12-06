package io.github.devpulse.server.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.server.ServerBootstrap;
import io.github.devpulse.server.ServerContext;
import io.github.devpulse.server.config.ServerSettings;
import io.github.devpulse.server.json.Json;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WorkflowPreviewTest {
    @TempDir Path directory;

    @Test
    void listsInvalidFilesAndOnlyPlansTheRequestedDefinition() throws Exception {
        var definitions = Files.createDirectory(directory.resolve(".workflow"));
        Files.writeString(
                definitions.resolve("build.yaml"),
                """
                tasks:
                  - id: test
                    needs: [compile]
                    spec: {run: 'true'}
                  - id: compile
                    spec: {run: 'true'}
                """);
        var invalid = "tasks: [\n";
        Files.writeString(definitions.resolve("broken.yaml"), invalid);
        try (var running =
                ServerBootstrap.start(
                        ServerContext.open(
                                new ServerSettings(
                                        "127.0.0.1",
                                        0,
                                        directory.resolve("server.json"),
                                        directory,
                                        directory.resolve("server.mv.db"))))) {
            var base = WorkflowApiTest.base(running);
            var scope = "?source=project&workspace=" + WorkflowApiTest.encode(directory);
            var list = WorkflowApiTest.get(base + scope);
            assertThat(list.statusCode()).isEqualTo(200);
            assertThat(Json.parse(list.body()).get("workflows").size()).isEqualTo(2);

            var preview = WorkflowApiTest.get(base + "/build" + scope + "&preview=true");
            assertThat(preview.statusCode()).isEqualTo(200);
            var tasks = Json.parse(preview.body()).get("preview").get("tasks");
            assertThat(tasks.size()).isEqualTo(2);
            assertThat(tasks.get(0).get("name").asText()).isEqualTo("compile");
            assertThat(tasks.get(1).get("needs").get(0).asText()).isEqualTo("compile");

            var broken = WorkflowApiTest.get(base + "/broken" + scope + "&preview=true");
            assertThat(broken.statusCode()).isEqualTo(200);
            var response = Json.parse(broken.body());
            assertThat(response.get("workflow").get("content").asText()).isEqualTo(invalid);
            assertThat(response.get("preview").get("error").asText()).isNotBlank();
        }
    }
}
