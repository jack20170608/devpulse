package io.github.devpulse.execution.workflow;

import io.github.devpulse.execution.workflow.ExpressionEngine.Condition;
import java.time.Duration;
import java.util.List;
import java.util.Map;

public record TaskDefinition(
        String id,
        Template name,
        List<String> needs,
        Map<String, Object> vars,
        TaskAction action,
        Condition when,
        String register,
        Loop loop,
        int retries,
        Duration delay,
        Condition until,
        List<String> tags,
        boolean noLog,
        LoopControl loopControl) {
    public TaskDefinition {
        needs = List.copyOf(needs);
        vars = VariableScope.immutable(vars);
        tags = List.copyOf(tags);
    }

    public record LoopControl(String indexVar, Template label, Duration pause) {
        public static final LoopControl DEFAULT = new LoopControl(null, null, Duration.ZERO);
    }

    public sealed interface Loop {
        List<?> items(VariableScope scope);

        record Literal(List<?> values) implements Loop {
            public Literal {
                values = values.stream().map(VariableScope::freeze).toList();
            }

            @Override
            public List<?> items(VariableScope scope) {
                return values;
            }
        }

        record Reference(Template template) implements Loop {
            @Override
            public List<?> items(VariableScope scope) {
                if (template.render(scope) instanceof List<?> list) return list;
                throw new IllegalArgumentException("loop must resolve to a list.");
            }
        }
    }
}
