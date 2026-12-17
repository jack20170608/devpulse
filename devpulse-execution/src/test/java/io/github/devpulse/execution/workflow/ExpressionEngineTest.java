package io.github.devpulse.execution.workflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ExpressionEngineTest {
    private final VariableScope scope =
            VariableScope.of(
                            Map.of(
                                    "meta",
                                    Map.of("code", 3, "text", "it's OK"),
                                    "targets",
                                    List.of("api", "web"),
                                    "literal",
                                    "{{ meta.code }}"))
                    .overlay(Collections.singletonMap("empty", null));

    @Test
    void evaluatesPrecedenceAndShortCircuitsButCollectsAllReferences() {
        var condition =
                ExpressionEngine.compile(
                        "not meta.code < 3 and (meta.text == 'it\\'s OK' or missing) or false and unknown");
        assertThat(condition.references())
                .containsExactlyInAnyOrder("meta.code", "meta.text", "missing", "unknown");
        assertThat(condition.test(scope)).isTrue();
        assertThat(
                        ExpressionEngine.compile("empty == null and meta.code >= -3 and 3 != 4")
                                .test(scope))
                .isTrue();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "missing == null",
                "meta.unknown",
                "not 1",
                "meta.code == '3'",
                "null < 2",
                "true and 1",
                "false or 'text'",
                "meta.text()",
                "3 + 1",
                "not",
                "a | b",
                "1 < 2 < 3",
                "a[0]",
                "true garbage",
                "(true",
                "true && false",
                "{{ meta.code }}"
            })
    void rejectsUnsupportedOrIllTypedConditions(String input) {
        assertThatThrownBy(() -> ExpressionEngine.compile(input).test(scope))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void templatesPreserveWholeValuesAndDoNotReinterpretShellOrVariableContent() {
        assertThat(new Template("{{ targets }}").render(scope)).isEqualTo(List.of("api", "web"));
        assertThat(new Template("{{ meta.code }}").render(scope)).isEqualTo(3);
        assertThat(new Template("{{ empty }}").render(scope)).isNull();
        assertThat(new Template("$HOME ${USER} {{ literal }} {{meta.code}}").text(scope))
                .isEqualTo("$HOME ${USER} {{ meta.code }} 3");
        assertThatThrownBy(() -> new Template("x{{ targets }}").render(scope))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Template("{{ meta | upper }}"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Template("{% if value %}"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void isolatesNullableItemsAndCurrentAttempts() {
        var items = new ArrayList<>(List.of("first", "last"));
        var first = scope.forItem(items, 0);
        var last = scope.forItem(items, 1);
        var result = TaskResult.skipped(null, TaskResult.SkipReason.CONDITION_FALSE);
        assertThat(
                        ExpressionEngine.compile("loop.first and loop.index == 1 and not loop.last")
                                .test(first))
                .isTrue();
        assertThat(
                        ExpressionEngine.compile(
                                        "loop.last and loop.index0 == 1 and item == 'last'")
                                .test(last))
                .isTrue();
        assertThat(last.forAttempt(result).resolve("result.attempts")).isEqualTo(0);
        assertThatThrownBy(() -> last.resolve("result")).hasMessageContaining("Undefined");
        assertThatThrownBy(() -> scope.resolve("loop")).hasMessageContaining("Undefined");
        var nested = scope.overlay(Map.of("input", items));
        items.clear();
        assertThat(nested.resolve("input")).isEqualTo(List.of("first", "last"));
        assertThat(scope.forItem(Collections.singletonList(null), 0).resolve("item")).isNull();
    }

    @Test
    void aggregatesActualAttemptsAndDistinguishesEmptySkippedAndAbortedLoops() {
        var skipped = TaskResult.skipped("a", TaskResult.SkipReason.CONDITION_FALSE);
        var success = TaskResult.attempt(TaskOutcome.SUCCESS, 1, 2, "b");
        var failure = TaskResult.attempt(TaskOutcome.FAILED, 2, 3, "c");
        var cancelled = TaskResult.attempt(TaskOutcome.CANCELLED, null, 1, "c");
        assertThat(TaskResult.aggregate(List.of()).skipReason())
                .isEqualTo(TaskResult.SkipReason.EMPTY_LOOP);
        assertThat(TaskResult.aggregate(List.of(skipped)).skipReason())
                .isEqualTo(TaskResult.SkipReason.ALL_ITEMS_SKIPPED);
        var failed = TaskResult.aggregate(List.of(skipped, success, failure));
        assertThat(failed.attempts()).isEqualTo(5);
        assertThat(failed.failed()).isTrue();
        assertThat(TaskResult.aggregate(List.of(success, cancelled)).outcome())
                .isEqualTo(TaskOutcome.CANCELLED);
        assertThatThrownBy(() -> TaskResult.aggregate(List.of(failure, success)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
