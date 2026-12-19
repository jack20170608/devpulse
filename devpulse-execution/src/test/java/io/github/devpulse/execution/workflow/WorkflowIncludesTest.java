package io.github.devpulse.execution.workflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WorkflowIncludesTest {
    @TempDir Path directory;

    private WorkflowConfiguration load(String yaml) throws IOException {
        return WorkflowConfiguration.load(directory, Path.of("flow.yaml"), yaml);
    }

    @Test
    void expandsStaticIncludesAndMergesVarsAndTags() throws Exception {
        Files.writeString(
                directory.resolve("common.yaml"),
                """
                tasks:
                  - {id: included, debug: "{{ message }}"}
                """);
        var config =
                load(
                        """
                        vars: {message: workflow}
                        tasks:
                          - include_tasks: common.yaml
                            vars: {message: included}
                            tags: [shared]
                          - {id: after, needs: [included], debug: after}
                        """);
        var plan = config.plan();
        assertThat(plan.tasks())
                .extracting(TaskDefinition::id)
                .containsExactly("included", "after");
        var included = plan.task("included");
        assertThat(included.vars()).containsEntry("message", "included");
        assertThat(included.tags()).containsExactly("shared");
        assertThat(plan.task("after").needs()).containsExactly("included");
    }

    @Test
    void supportsTaskListIncludeFiles() throws Exception {
        Files.writeString(
                directory.resolve("list.yaml"),
                """
                - {id: from-list, debug: list}
                """);
        var plan = load("tasks:\n  - include_tasks: list.yaml\n").plan();
        assertThat(plan.tasks()).extracting(TaskDefinition::id).containsExactly("from-list");
    }

    @Test
    void rejectsIncludeCycles() throws Exception {
        Files.writeString(directory.resolve("a.yaml"), "tasks:\n  - include_tasks: a.yaml\n");
        assertThatThrownBy(() -> WorkflowConfiguration.load(directory, Path.of("a.yaml")))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("Include cycle");
    }

    @Test
    void loadsRolesWithDefaultsVarsTagsAndWorkspacePrecedence() throws Exception {
        var role = directory.resolve("roles/web");
        Files.createDirectories(role.resolve("tasks"));
        Files.createDirectories(role.resolve("defaults"));
        Files.createDirectories(role.resolve("vars"));
        Files.writeString(
                role.resolve("tasks/main.yaml"),
                """
                tasks:
                  - {id: role-task, tags: [role], debug: "{{ value }}"}
                """);
        Files.writeString(role.resolve("defaults/main.yaml"), "value: default\n");
        Files.writeString(role.resolve("vars/main.yaml"), "value: role\n");
        var config =
                load(
                        """
                        vars: {value: workflow}
                        roles: [web]
                        tasks:
                          - {id: main, debug: main}
                        """);
        var roleTask = config.plan().task("role-task");
        assertThat(roleTask.vars()).containsEntry("value", "role");
        assertThat(roleTask.tags()).contains("role");
    }

    @Test
    void selectsTagsAndSkipTagsWithDependenciesAndDescendants() throws Exception {
        var plan =
                load("""
                tasks:
                  - {id: a, tags: [setup], debug: a}
                  - {id: b, debug: b}
                  - {id: c, needs: [a], tags: [test], debug: c}
                  - {id: d, needs: [b], tags: [other], debug: d}
                """)
                        .plan();
        assertThat(plan.select(java.util.List.of("test"), java.util.List.of()).tasks())
                .extracting(TaskDefinition::id)
                .containsExactly("a", "c");
        assertThat(plan.select(java.util.List.of(), java.util.List.of("setup")).tasks())
                .extracting(TaskDefinition::id)
                .containsExactly("b", "d");
        assertThatThrownBy(() -> plan.select(java.util.List.of("missing"), java.util.List.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("No tasks matched");
    }
}
