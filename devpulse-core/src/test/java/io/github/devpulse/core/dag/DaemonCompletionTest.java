package io.github.devpulse.core.dag;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

class DaemonCompletionTest {
    @Test
    void completionReleasesTheOnlySlotWithoutInventingHealth() throws InterruptedException {
        var key = TaskKey.of("service", String.class);
        var consumer = TaskKey.of("consumer", String.class);
        DagDaemon<String> service =
                new DagDaemon<>() {
                    @Override
                    public Optional<String> completeWithoutStarting(TaskContext context) {
                        return Optional.of("offline");
                    }

                    @Override
                    public Handle<String> start(TaskContext context) {
                        return fail("A completed node must not start a service.");
                    }
                };
        var workflow =
                DagWorkflow.builder()
                        .daemon(key, List.of(), service, DaemonOptions.DEFAULT)
                        .task(consumer, List.of(key), ctx -> ctx.result(key))
                        .build();
        var result = workflow.newRun(1).execute();
        assertEquals(DagRun.RunState.SUCCESS, result.state());
        assertEquals("offline", result.result(consumer));
        assertTrue(result.daemons().isEmpty());
    }

    @Test
    void monitorsStartedHandlesAndFailsWhenHealthIsLost() throws InterruptedException {
        var key = TaskKey.of("service", String.class);
        var consumer = TaskKey.of("consumer", String.class);
        var lost = new AtomicBoolean();
        var workflow =
                DagWorkflow.builder()
                        .daemon(
                                key,
                                List.of(),
                                context ->
                                        new DagDaemon.Handle<String>() {
                                            @Override
                                            public String value() {
                                                return "online";
                                            }

                                            @Override
                                            public DagDaemon.Health check() {
                                                return lost.get()
                                                        ? DagDaemon.Health.EXITED
                                                        : DagDaemon.Health.READY;
                                            }
                                        },
                                DaemonOptions.DEFAULT)
                        .task(
                                consumer,
                                List.of(key),
                                context -> {
                                    lost.set(true);
                                    return context.result(key);
                                })
                        .build();
        var result = workflow.newRun(1).execute();
        assertEquals(DagRun.RunState.FAILED, result.state());
        assertEquals(DagDaemon.Health.EXITED, result.daemon(key).health());
    }

    @Test
    void startupStillTimesOutWithoutReleasingDependents() throws InterruptedException {
        var key = TaskKey.of("service", String.class);
        var consumer = TaskKey.of("consumer", String.class);
        var options =
                new DaemonOptions(
                        Duration.ofMillis(100), Duration.ofMillis(10), Duration.ofSeconds(1));
        var workflow =
                DagWorkflow.builder()
                        .daemon(
                                key,
                                List.of(),
                                context -> {
                                    Thread.sleep(Duration.ofSeconds(10));
                                    return fail("Startup must be interrupted.");
                                },
                                options)
                        .task(
                                consumer,
                                List.of(key),
                                context -> fail("Service never became ready."))
                        .build();
        var result = workflow.newRun(1).execute();
        assertEquals(DagRun.NodeState.TIMED_OUT, result.task(key).state());
        assertEquals(DagRun.NodeState.SKIPPED, result.task(consumer).state());
    }
}
