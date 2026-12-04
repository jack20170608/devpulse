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
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

@ResourceLock(Resources.SYSTEM_PROPERTIES)
class UserWorkflowApiTest {
    @Test
    void userFilesDoNotRequireAWorkspaceAndAutoPrefersProject(@TempDir Path directory)
            throws Exception {
        var oldHome = System.getProperty("user.home");
        try {
            System.setProperty("user.home", directory.toString());
            var settings =
                    new ServerSettings(
                            "127.0.0.1",
                            0,
                            directory.resolve("server.json"),
                            directory,
                            directory.resolve("server.mv.db"));
            try (var running = ServerBootstrap.start(ServerContext.open(settings))) {
                var content = "tasks:\n  - id: check\n    spec:\n      run: 'true'\n";
                var base = WorkflowApiTest.base(running);
                var user = base + "/build?source=user";
                assertThat(WorkflowApiTest.put(user, content, null, "*").statusCode())
                        .isEqualTo(200);
                assertThat(Files.readString(directory.resolve(".devpulse/workflows/build.yaml")))
                        .isEqualTo(content);
                var project =
                        base
                                + "/build?source=project&workspace="
                                + WorkflowApiTest.encode(directory);
                assertThat(
                                WorkflowApiTest.put(project, content + "# project\n", null, "*")
                                        .statusCode())
                        .isEqualTo(200);
                var auto =
                        WorkflowApiTest.get(
                                base + "/build?workspace=" + WorkflowApiTest.encode(directory));
                assertThat(Json.parse(auto.body()).get("workflow").get("source").asText())
                        .isEqualTo("project");
                assertThat(
                                Json.parse(WorkflowApiTest.get(user).body())
                                        .get("workflow")
                                        .get("source")
                                        .asText())
                        .isEqualTo("user");
            }
        } finally {
            System.setProperty("user.home", oldHome);
        }
    }
}
