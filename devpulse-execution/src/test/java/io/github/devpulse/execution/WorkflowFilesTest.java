package io.github.devpulse.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

@ResourceLock(Resources.SYSTEM_PROPERTIES)
class WorkflowFilesTest {
    @Test
    void selectsSourcesAndRejectsTraversal(@TempDir Path temp) throws Exception {
        var previousHome = System.getProperty("user.home");
        try {
            System.setProperty("user.home", temp.resolve("home").toString());
            var workspace = Files.createDirectory(temp.resolve("workspace"));
            var project = Files.createDirectory(workspace.resolve(".workflow"));
            var user = Files.createDirectories(WorkflowFiles.userDirectory());
            var projectFile = Files.writeString(project.resolve("check.yaml"), "project");
            var userFile = Files.writeString(user.resolve("check.yaml"), "user");
            assertThat(WorkflowFiles.resolve(workspace, "auto", "check")).isEqualTo(projectFile);
            assertThat(WorkflowFiles.resolve(workspace, "user", "check")).isEqualTo(userFile);
            assertThat(WorkflowFiles.source(workspace, projectFile)).isEqualTo("project");
            assertThat(WorkflowFiles.source(workspace, userFile)).isEqualTo("user");
            Files.delete(projectFile);
            assertThat(WorkflowFiles.resolve(workspace, "auto", "check")).isEqualTo(userFile);
            assertThatThrownBy(() -> WorkflowFiles.resolve(workspace, "project", "../check"))
                    .hasMessageContaining("Invalid workflow name");
            assertThatThrownBy(() -> WorkflowFiles.resolve(workspace, "project", "check"))
                    .hasMessageContaining("Workflow not found");
        } finally {
            System.setProperty("user.home", previousHome);
        }
    }
}
