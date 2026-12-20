package io.github.devpulse.execution.workflow.integration;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.devpulse.bash.DaemonManager;
import io.github.devpulse.execution.RunHistory;
import io.github.devpulse.execution.WorkflowRun;
import io.github.devpulse.execution.workflow.TaskOutcome;
import io.github.devpulse.execution.workflow.TaskResult;
import io.github.devpulse.storage.jdbi.JdbiRunStore;
import java.nio.file.Files;
import org.junit.jupiter.api.Test;

class DaemonComponentIntegrationTest extends WorkflowComponentSupport {
    @Test
    void startsReadyReleasesDependentsAndStopsOnDemand() throws Exception {
        Files.writeString(workspace.resolve("ready-marker"), "x");
        var recorded = runRecorded(yaml("daemon/ready.yaml"));

        assertThat(recorded.outcome().state()).isEqualTo(RunHistory.State.SUCCESS);
        assertThat(recorded.outcome().daemons()).isEqualTo(WorkflowRun.DaemonOutcome.NONE);
        assertThat(Files.readString(workspace.resolve("used.txt"))).isEqualTo("1:false");
        assertThat(recorded.task("service").outcome()).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(recorded.task("service").state()).isEqualTo(RunHistory.State.READY);
        assertThat(recorded.task("check").outcome()).isEqualTo(TaskOutcome.SUCCESS);
        try (var store = JdbiRunStore.open(workspace.resolve("central"))) {
            store.migrate();
            var serviceId = recorded.task("service").id();
            var daemon = store.daemons(recorded.runId()).get(serviceId).getFirst();
            assertThat(daemon.stoppedAt()).isNull();
            assertThat(DaemonManager.mayBeRunning(daemon)).isTrue();
            DaemonManager.stop(store, recorded.runDirectory(), serviceId);
            var stopped = store.daemons(recorded.runId()).get(serviceId).getFirst();
            assertThat(stopped.stoppedAt()).isNotNull();
            assertThat(DaemonManager.mayBeRunning(stopped)).isFalse();
        }
        assertThat(workspace.resolve("stop-service")).exists();
    }

    @Test
    void skipsWhenFalseWithoutProcessOrDaemonRecord() throws Exception {
        var recorded = runRecorded(yaml("daemon/skip.yaml"));

        assertThat(recorded.outcome().state()).isEqualTo(RunHistory.State.SUCCESS);
        var service = recorded.task("service");
        assertThat(service.outcome()).isEqualTo(TaskOutcome.SKIPPED);
        assertThat(service.skipReason()).isEqualTo(TaskResult.SkipReason.CONDITION_FALSE);
        assertThat(service.attempts()).isZero();
        assertThat(service.daemonHealth()).isNull();
        assertThat(recorded.task("after").outcome()).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(workspace.resolve("should-not-run")).doesNotExist();
        try (var store = JdbiRunStore.open(workspace.resolve("central"))) {
            store.migrate();
            assertThat(store.daemons(recorded.runId())).isEmpty();
        }
    }

    @Test
    void reportsNeverReadyWhenReadinessTimesOutAndSkipsDependents() throws Exception {
        var recorded = runRecorded(yaml("daemon/not-ready.yaml"));

        assertThat(recorded.outcome().state()).isEqualTo(RunHistory.State.FAILED);
        assertThat(recorded.outcome().daemons()).isEqualTo(WorkflowRun.DaemonOutcome.NEVER_READY);
        assertThat(recorded.outcome().failed()).isEqualTo(1);
        assertThat(recorded.outcome().skipped()).isEqualTo(1);
        assertThat(recorded.task("service").outcome()).isEqualTo(TaskOutcome.FAILED);
        assertThat(recorded.task("after").state()).isEqualTo(RunHistory.State.SKIPPED);
        assertThat(recorded.task("after").skipReason())
                .isEqualTo(TaskResult.SkipReason.DEPENDENCY_FAILED);
    }
}
