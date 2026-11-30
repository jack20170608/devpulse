package io.github.devpulse.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.devpulse.storage.jdbi.ContentHash;
import io.github.devpulse.storage.jdbi.JdbiRunStore;
import io.github.devpulse.storage.model.WorkflowRecord;
import io.github.devpulse.storage.model.WorkflowRevisionRecord;
import io.github.devpulse.storage.model.WorkspaceRecord;
import java.io.IOException;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Guards the workflow registry: every push is an immutable revision, the head moves forward, and a
 * push based on a stale revision is refused instead of overwriting newer content.
 */
class WorkflowStoreTest {
    private JdbiRunStore store;

    @BeforeEach
    void open() throws IOException {
        store = JdbiRunStore.open("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        store.migrate();
    }

    @AfterEach
    void close() throws IOException {
        store.close();
    }

    private static WorkspaceRecord workspace(String path) {
        var now = Instant.now();
        return new WorkspaceRecord(UUID.randomUUID().toString(), path, path, now, now);
    }

    @Test
    void createsTheFirstRevisionWithAContentHash() throws IOException {
        var workspace = workspace("/tmp/one");
        var content = "tasks:\n  - id: check\n    spec:\n      run: 'true'\n";

        var head = store.push(workspace, "build", "Build", content, null);

        assertThat(head.revision()).isEqualTo(1);
        assertThat(head.name()).isEqualTo("Build");
        assertThat(head.contentHash()).isEqualTo(ContentHash.sha256(content));
        var stored = store.findWorkflow(workspace.id(), "build").orElseThrow();
        assertThat(stored.revision()).isEqualTo(1);
        assertThat(stored.content()).isEqualTo(content);
        assertThat(stored.contentHash()).isEqualTo(head.contentHash());
        assertThat(store.listRevisions(workspace.id(), "build", 10)).hasSize(1);
    }

    @Test
    void advancesTheHeadAndKeepsEveryRevision() throws IOException {
        var workspace = workspace("/tmp/two");
        var first = "tasks:\n  - id: a\n    spec:\n      run: 'true'\n";
        var second = first + "  - id: b\n    spec:\n      run: 'true'\n";

        var revisionOne = store.push(workspace, "build", null, first, null);
        var revisionTwo = store.push(workspace, "build", null, second, 1);

        assertThat(revisionTwo.revision()).isEqualTo(2);
        assertThat(store.findWorkflow(workspace.id(), "build").orElseThrow().content())
                .isEqualTo(second);
        assertThat(store.listRevisions(workspace.id(), "build", 10))
                .extracting(WorkflowRevisionRecord::revision, WorkflowRevisionRecord::content)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(2, second),
                        org.assertj.core.groups.Tuple.tuple(1, first));
    }

    @Test
    void refusesAStaleBaseRevisionAndLeavesTheHeadAlone() throws IOException {
        var workspace = workspace("/tmp/three");
        var content = "tasks:\n  - id: a\n    spec:\n      run: 'true'\n";
        store.push(workspace, "build", null, content, null);

        assertThatThrownBy(() ->
                        store.push(
                                workspace,
                                "build",
                                null,
                                content + "  - id: b\n    spec:\n      run: 'true'\n",
                                0))
                .isInstanceOf(WorkflowConflictException.class)
                .satisfies(exception ->
                        assertThat(((WorkflowConflictException) exception).current().revision())
                                .isEqualTo(1));
        assertThat(store.findWorkflow(workspace.id(), "build").orElseThrow().revision())
                .isEqualTo(1);
        assertThat(store.listRevisions(workspace.id(), "build", 10)).hasSize(1);
    }

    @Test
    void aNullBaseRevisionOverwritesTheHead() throws IOException {
        var workspace = workspace("/tmp/four");
        store.push(workspace, "build", null, "tasks: []\n", null);

        var head = store.push(workspace, "build", null, "tasks: []\n", null);

        assertThat(head.revision()).isEqualTo(2);
    }

    @Test
    void listsWorkflowsPerWorkspaceAndKeepsWorkspacesApart() throws IOException {
        var one = workspace("/tmp/five");
        var two = workspace("/tmp/six");
        store.push(one, "build", null, "tasks: []\n", null);
        store.push(one, "deploy", null, "tasks: []\n", null);
        store.push(two, "build", null, "tasks: []\n", null);

        assertThat(store.listWorkflows(one.id()))
                .extracting(WorkflowRecord::workflowId)
                .containsExactly("build", "deploy");
        assertThat(store.listWorkflows(two.id()))
                .extracting(WorkflowRecord::workflowId)
                .containsExactly("build");
    }

    @Test
    void rejectsAnInvalidWorkflowIdOrBlankContent() {
        var workspace = workspace("/tmp/seven");

        assertThatThrownBy(() -> store.push(workspace, "Build", null, "tasks: []\n", null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("[a-z][a-z0-9_-]*");
        assertThatThrownBy(() -> store.push(workspace, "build", null, "   ", null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must not be blank");
    }
}
