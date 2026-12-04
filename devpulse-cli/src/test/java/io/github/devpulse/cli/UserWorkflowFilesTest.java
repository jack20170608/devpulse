package io.github.devpulse.cli;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.devpulse.execution.PlanManifest;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

@ResourceLock(Resources.SYSTEM_PROPERTIES)
class UserWorkflowFilesTest {
    @Test
    void resolvesProjectBeforeUserAndKeepsExplicitPaths(@TempDir Path temp) throws Exception {
        var oldHome = System.getProperty("user.home");
        try {
            System.setProperty("user.home", temp.resolve("home").toString());
            var workspace = Files.createDirectory(temp.resolve("workspace"));
            var user = Files.createDirectories(WorkflowFiles.userDirectory());
            var personal = Files.writeString(user.resolve("build.yaml"), "user");
            assertThat(WorkflowFiles.resolve(workspace, Path.of(".workflow"), "build"))
                    .isEqualTo(personal);
            assertThat(WorkflowFiles.source(workspace, personal)).isEqualTo("user");

            var project = Files.createDirectory(workspace.resolve(".workflow"));
            var local = Files.writeString(project.resolve("build.yaml"), "project");
            assertThat(WorkflowFiles.resolve(workspace, Path.of(".workflow"), "build"))
                    .isEqualTo(local);
            assertThat(WorkflowFiles.resolve(workspace, Path.of(".workflow"), personal.toString()))
                    .isEqualTo(personal);
            assertThat(WorkflowFiles.available(workspace, Path.of(".workflow")))
                    .containsExactly("build (project)", "build (user)");
            assertThatThrownBy(() ->
                            WorkflowFiles.resolve(
                                    workspace, Path.of(".workflow"), "./missing.yaml"))
                    .hasMessageContaining("missing.yaml")
                    .hasMessageNotContaining("Available:");
            assertThatThrownBy(
                            () -> WorkflowFiles.resolve(workspace, Path.of(".workflow"), "missing"))
                    .hasMessageContaining("build (project)")
                    .hasMessageContaining("build (user)");
        } finally {
            System.setProperty("user.home", oldHome);
        }
    }

    @Test
    void configuredProjectDirectoryStillPrecedesUserFiles(@TempDir Path temp) throws Exception {
        var oldHome = System.getProperty("user.home");
        try {
            System.setProperty("user.home", temp.resolve("home").toString());
            var workspace = Files.createDirectory(temp.resolve("workspace"));
            var user = Files.createDirectories(WorkflowFiles.userDirectory());
            var personal = Files.writeString(user.resolve("build.yaml"), "user");
            var configured = Files.createDirectory(workspace.resolve("custom"));
            var local = Files.writeString(configured.resolve("build.yaml"), "project");
            assertThat(WorkflowFiles.resolve(workspace, Path.of("custom"), "build"))
                    .isEqualTo(local);
            Files.delete(local);
            assertThat(WorkflowFiles.resolve(workspace, Path.of("custom"), "build"))
                    .isEqualTo(personal);
        } finally {
            System.setProperty("user.home", oldHome);
        }
    }

    @Test
    void retryKeepsTheRecordedPathInsteadOfLookingUpAName(@TempDir Path temp) throws Exception {
        var oldHome = System.getProperty("user.home");
        try {
            System.setProperty("user.home", temp.resolve("home").toString());
            var workspace = Files.createDirectory(temp.resolve("workspace"));
            var personal = WorkflowFiles.userDirectory().resolve("build.yaml");
            var local =
                    Files.createDirectories(workspace.resolve(".workflow")).resolve("build.yaml");
            Files.writeString(local, "project");
            var ref = new PlanManifest.WorkflowRef("build", personal.toString(), null, "hash");
            var manifest =
                    new PlanManifest(
                            "build", workspace.toString(), 1, null, null, null, Map.of(), ref);
            assertThat(WorkflowFiles.recorded(workspace, manifest)).isEqualTo(personal);
            assertThat(Files.exists(WorkflowFiles.recorded(workspace, manifest))).isFalse();
            var missing =
                    new PlanManifest("build", workspace.toString(), 1, null, null, null, Map.of());
            assertThatThrownBy(() -> WorkflowFiles.recorded(workspace, missing))
                    .hasMessageContaining("does not record a workflow path");
        } finally {
            System.setProperty("user.home", oldHome);
        }
    }
}
