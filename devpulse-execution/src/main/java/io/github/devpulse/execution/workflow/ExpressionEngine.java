package io.github.devpulse.execution.workflow;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/** Parses only the workflow condition grammar. Evaluation never calls user methods. */
public final class ExpressionEngine {
    static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");
    static final Pattern PATH =
            Pattern.compile("[A-Za-z_][A-Za-z0-9_]*(?:\\.[A-Za-z_][A-Za-z0-9_]*)*+");
    static final Set<String> KEYWORDS = Set.of("true", "false", "null", "and", "or", "not");
    private static final Set<String> COMPARISONS = Set.of("==", "!=", "<", "<=", ">", ">=");
    private static final Pattern TOKEN =
            Pattern.compile(PATH.pattern() + "|-?[0-9]+|[()]|[=!<>]=|[<>]");

    public record Condition(
            String source, Set<String> references, Predicate<VariableScope> evaluator) {
        public Condition {
            references = Set.copyOf(references);
        }

        public boolean test(VariableScope scope) {
            return evaluator.test(scope);
        }
    }

    private interface Value {
        Object get(VariableScope scope);
    }

    private final String source;
    private final Set<String> references = new LinkedHashSet<>();
    private int position;
    private String token;

    private ExpressionEngine(String source) {
        this.source = source;
        advance();
    }

    public static Condition compile(String source) {
        var parser = new ExpressionEngine(source);
        var value = parser.or(0);
        if (!parser.token.isEmpty()) {
            throw parser.invalid("Unexpected token");
        }
        return new Condition(source, parser.references, scope -> bool(value.get(scope)));
    }

    private Value or(int depth) {
        var terms = new ArrayList<Value>();
        do {
            terms.add(and(depth));
        } while (accept("or"));
        if (terms.size() == 1) return terms.getFirst();
        return scope -> {
            for (var term : terms) {
                if (bool(term.get(scope))) return true;
            }
            return false;
        };
    }

    private Value and(int depth) {
        var terms = new ArrayList<Value>();
        do {
            terms.add(not(depth));
        } while (accept("and"));
        if (terms.size() == 1) return terms.getFirst();
        return scope -> {
            for (var term : terms) {
                if (!bool(term.get(scope))) return false;
            }
            return true;
        };
    }

    private Value not(int depth) {
        if (depth > 64) throw invalid("Expression nesting exceeds 64 levels");
        if (accept("not")) {
            var operand = not(depth + 1);
            return scope -> !bool(operand.get(scope));
        }
        var left = primary(depth);
        var operator = token;
        if (!COMPARISONS.contains(operator)) return left;
        advance();
        var right = primary(depth);
        return scope -> compare(left.get(scope), operator, right.get(scope));
    }

    private Value primary(int depth) {
        if (accept("(")) {
            var value = or(depth + 1);
            if (!accept(")")) throw invalid("Expected ')'");
            return value;
        }
        var text = token;
        if (text.isEmpty()) throw invalid("Expected value");
        advance();
        return switch (text) {
            case "true" -> scope -> true;
            case "false" -> scope -> false;
            case "null" -> scope -> null;
            default -> {
                char first = text.charAt(0);
                if (first == '\'' || first == '"') {
                    var literal = text.substring(1);
                    yield scope -> literal;
                }
                if (first == '-' || Character.isDigit(first)) {
                    var integer = new BigInteger(text);
                    yield scope -> integer;
                }
                if (!PATH.matcher(text).matches() || KEYWORDS.contains(text)) {
                    throw invalid("Expected variable path or literal");
                }
                references.add(text);
                yield scope -> scope.resolve(text);
            }
        };
    }

    private boolean accept(String expected) {
        if (!expected.equals(token)) return false;
        advance();
        return true;
    }

    private void advance() {
        while (position < source.length() && Character.isWhitespace(source.charAt(position))) {
            position++;
        }
        if (position == source.length()) {
            token = "";
            return;
        }
        char first = source.charAt(position);
        if (first == '\'' || first == '"') {
            position++;
            var quoted = new StringBuilder().append(first);
            while (position < source.length()) {
                char c = source.charAt(position++);
                if (c == first) {
                    token = quoted.toString();
                    return;
                }
                if (c == '\\' && position < source.length()) {
                    c = source.charAt(position++);
                    if (c != first && c != '\\') throw invalid("Unsupported escape");
                }
                quoted.append(c);
            }
            throw invalid("Unterminated string");
        }
        var matcher = TOKEN.matcher(source).region(position, source.length());
        if (!matcher.lookingAt()) throw invalid("Unexpected character");
        token = matcher.group();
        position = matcher.end();
    }

    private IllegalArgumentException invalid(String message) {
        return new IllegalArgumentException(message + " at expression offset " + position);
    }

    private static boolean bool(Object value) {
        if (value instanceof Boolean bool) return bool;
        throw new IllegalArgumentException("Expected a boolean expression.");
    }

    private static boolean compare(Object left, String op, Object right) {
        boolean equality = op.equals("==") || op.equals("!=");
        if (equality && (left == null || right == null)) {
            return op.equals("==") == (left == right);
        }
        int order;
        if (left instanceof String a && right instanceof String b) {
            order = a.compareTo(b);
        } else if (left instanceof Boolean a && right instanceof Boolean b && equality) {
            order = a.compareTo(b);
        } else if (integer(left) && integer(right)) {
            order = new BigInteger(left.toString()).compareTo(new BigInteger(right.toString()));
        } else {
            throw new IllegalArgumentException("Incompatible comparison operands for " + op);
        }
        return switch (op) {
            case "==" -> order == 0;
            case "!=" -> order != 0;
            case "<" -> order < 0;
            case "<=" -> order <= 0;
            case ">" -> order > 0;
            case ">=" -> order >= 0;
            default -> throw new IllegalArgumentException("Unknown operator: " + op);
        };
    }

    private static boolean integer(Object value) {
        return value instanceof Integer || value instanceof Long || value instanceof BigInteger;
    }
}
