package io.github.devpulse.core.dag;

import java.util.Optional;

@FunctionalInterface
public interface DagDaemon<T> {
    /** A completed value needs neither a live handle nor ongoing health checks. */
    default Optional<T> completeWithoutStarting(TaskContext context) throws Exception {
        return Optional.empty();
    }

    Handle<T> start(TaskContext context) throws Exception;

    enum Health {
        STARTING,
        READY,
        UNAVAILABLE,
        EXITED,
        UNKNOWN
    }

    interface Handle<T> {
        T value();

        Health check() throws Exception;
    }
}
