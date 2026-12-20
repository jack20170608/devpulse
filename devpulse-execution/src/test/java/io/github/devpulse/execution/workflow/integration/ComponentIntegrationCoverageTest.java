package io.github.devpulse.execution.workflow.integration;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.execution.workflow.TaskAction;
import org.junit.jupiter.api.Test;

/** Every action component must have its own integration test class. */
class ComponentIntegrationCoverageTest {
    private static final String PACKAGE = "io.github.devpulse.execution.workflow.integration.";

    @Test
    void everyActionHasADedicatedComponentIntegrationTest() throws Exception {
        var actions = TaskAction.class.getPermittedSubclasses();
        assertThat(actions).isNotEmpty();
        for (var action : actions) {
            var name = PACKAGE + action.getSimpleName() + "ComponentIntegrationTest";
            assertThat(Class.forName(name))
                    .as("integration test for component %s", action.getSimpleName())
                    .isNotNull();
        }
    }
}
