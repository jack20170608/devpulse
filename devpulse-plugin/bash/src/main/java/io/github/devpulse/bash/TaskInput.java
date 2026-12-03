package io.github.devpulse.bash;

import java.util.Objects;

/** A value handed to a task as an environment variable; never spliced into script text. */
public sealed interface TaskInput {
    /** A fixed value written in the workflow file. */
    record Literal(String value) implements TaskInput {
        public Literal {
            Objects.requireNonNull(value, "value");
        }
    }

    /** One declared output of a direct dependency, resolved when the task starts. */
    record OutputRef(String task, String key) implements TaskInput {
        public OutputRef {
            Objects.requireNonNull(task, "task");
            Objects.requireNonNull(key, "key");
        }
    }
}
