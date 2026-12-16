package io.github.devpulse.execution;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The small expression language used by {@code when}, {@code until}, {@code failed_when} and
 * {@code {{ var.path }}} templates. It intentionally supports only literals, dotted lookups,
 * comparisons and boolean operators.
 */
public final class ExpressionEngine {
    private static final Pattern TEMPLATE =
            Pattern.compile(
                    "\\{\\{\\s*([A-Za-z_][A-Za-z0-9_]*(?:\\.[A-Za-z_][A-Za-z0-9_]*)*)\\s*\\}\\}");

    private ExpressionEngine() {}

    public static Object evaluate(String source, Map<String, Object> scope) {
        Objects.requireNonNull(source, "source");
        return evaluate(parse(source), Objects.requireNonNull(scope, "scope"));
    }

    public static boolean evaluateBoolean(String source, Map<String, Object> scope) {
        var value = evaluate(source, scope);
        if (!(value instanceof Boolean bool)) {
            throw new ExpressionException("Expression must produce a boolean: " + source);
        }
        return bool;
    }

    public static void validateExpression(String source) {
        parse(source);
    }

    public static String render(String template, Map<String, Object> scope) {
        if (template == null) {
            return null;
        }
        var matcher = TEMPLATE.matcher(template);
        var result = new StringBuilder();
        var last = 0;
        while (matcher.find()) {
            result.append(template, last, matcher.start());
            var value = resolvePath(matcher.group(1), scope);
            if (value == null
                    || value instanceof String
                    || value instanceof Number
                    || value instanceof Boolean) {
                result.append(value == null ? "" : String.valueOf(value));
            } else {
                throw new ExpressionException(
                        "Only scalar values can be interpolated: " + matcher.group(1));
            }
            last = matcher.end();
        }
        result.append(template.substring(last));
        var rendered = result.toString();
        if (rendered.contains("{{") || rendered.contains("}}")) {
            throw new ExpressionException("Invalid template: " + template);
        }
        return rendered;
    }

    public static Object templateValue(Object value, Map<String, Object> scope) {
        if (value instanceof String text) {
            var matcher = TEMPLATE.matcher(text);
            if (matcher.matches()) {
                return resolvePath(matcher.group(1), scope);
            }
            return render(text, scope);
        }
        if (value instanceof Map<?, ?> map) {
            var result = new java.util.LinkedHashMap<String, Object>();
            for (var entry : map.entrySet()) {
                result.put(String.valueOf(entry.getKey()), templateValue(entry.getValue(), scope));
            }
            return result;
        }
        if (value instanceof List<?> list) {
            return list.stream().map(item -> templateValue(item, scope)).toList();
        }
        return value;
    }

    public static Set<String> variablesInExpression(String source) {
        var result = new LinkedHashSet<String>();
        var tokens = tokenize(source);
        for (var index = 0; index < tokens.size(); index++) {
            var token = tokens.get(index);
            if (token.kind() != Kind.IDENT
                    || isKeyword(token.text())
                    || (index > 0 && tokens.get(index - 1).text().equals("."))) {
                continue;
            }
            result.add(token.text());
        }
        return result;
    }

    public static Set<String> variablesInTemplate(String template) {
        var result = new LinkedHashSet<String>();
        if (template == null) {
            return result;
        }
        var matcher = TEMPLATE.matcher(template);
        while (matcher.find()) {
            var root = matcher.group(1);
            var dot = root.indexOf('.');
            result.add(dot < 0 ? root : root.substring(0, dot));
        }
        return result;
    }

    public static void validateTemplate(String template) {
        if (template == null || !template.contains("{{") && !template.contains("}}")) {
            return;
        }
        var matcher = TEMPLATE.matcher(template);
        var stripped = matcher.replaceAll("");
        if (stripped.contains("{{") || stripped.contains("}}")) {
            throw new ExpressionException("Invalid template: " + template);
        }
    }

    static Object resolvePath(String path, Map<String, Object> scope) {
        var parts = path.split("\\.");
        if (!scope.containsKey(parts[0])) {
            throw new ExpressionException("Undefined variable: " + parts[0]);
        }
        Object value = scope.get(parts[0]);
        for (var index = 1; index < parts.length; index++) {
            if (!(value instanceof Map<?, ?> map)) {
                throw new ExpressionException("Cannot read " + path + ": not an object.");
            }
            if (!map.containsKey(parts[index])) {
                throw new ExpressionException("Undefined path: " + path);
            }
            value = map.get(parts[index]);
        }
        return value;
    }

    private static Object evaluate(Expr expr, Map<String, Object> scope) {
        return switch (expr) {
            case Literal literal -> literal.value();
            case Variable variable -> resolvePath(variable.path(), scope);
            case Not not -> {
                var value = evaluate(not.value(), scope);
                if (!(value instanceof Boolean bool)) {
                    throw new ExpressionException("'not' requires a boolean.");
                }
                yield !bool;
            }
            case And and -> {
                var left = evaluateBoolean(and.left(), scope);
                if (!left) {
                    yield false;
                }
                yield evaluateBoolean(and.right(), scope);
            }
            case Or or -> {
                var left = evaluateBoolean(or.left(), scope);
                if (left) {
                    yield true;
                }
                yield evaluateBoolean(or.right(), scope);
            }
            case Binary binary -> compare(binary.operator(), evaluate(binary.left(), scope), evaluate(binary.right(), scope));
        };
    }

    private static boolean evaluateBoolean(Expr expr, Map<String, Object> scope) {
        var value = evaluate(expr, scope);
        if (!(value instanceof Boolean bool)) {
            throw new ExpressionException("Boolean expression expected.");
        }
        return bool;
    }

    private static Object compare(String operator, Object left, Object right) {
        return switch (operator) {
            case "==" -> equal(left, right);
            case "!=" -> !equal(left, right);
            case "<", "<=", ">", ">=" -> ordered(operator, left, right);
            default -> throw new ExpressionException("Unknown operator: " + operator);
        };
    }

    private static boolean equal(Object left, Object right) {
        if (left instanceof Number a && right instanceof Number b) {
            return Double.compare(a.doubleValue(), b.doubleValue()) == 0;
        }
        return Objects.equals(left, right);
    }

    private static boolean ordered(String operator, Object left, Object right) {
        int comparison;
        if (left instanceof Number a && right instanceof Number b) {
            comparison = Double.compare(a.doubleValue(), b.doubleValue());
        } else if (left instanceof String a && right instanceof String b) {
            comparison = a.compareTo(b);
        } else {
            throw new ExpressionException("Comparison requires two numbers or two strings.");
        }
        return switch (operator) {
            case "<" -> comparison < 0;
            case "<=" -> comparison <= 0;
            case ">" -> comparison > 0;
            case ">=" -> comparison >= 0;
            default -> throw new ExpressionException("Unknown operator: " + operator);
        };
    }

    private static Expr parse(String source) {
        Objects.requireNonNull(source, "source");
        var parser = new Parser(tokenize(source));
        var result = parser.parseOr();
        parser.expectEnd();
        return result;
    }

    private static List<Token> tokenize(String source) {
        var tokens = new ArrayList<Token>();
        var index = 0;
        while (index < source.length()) {
            var ch = source.charAt(index);
            if (Character.isWhitespace(ch)) {
                index++;
                continue;
            }
            if (Character.isLetter(ch) || ch == '_') {
                var start = index++;
                while (index < source.length()) {
                    var next = source.charAt(index);
                    if (!Character.isLetterOrDigit(next) && next != '_') {
                        break;
                    }
                    index++;
                }
                tokens.add(new Token(Kind.IDENT, source.substring(start, index), null));
                continue;
            }
            if (Character.isDigit(ch)) {
                var start = index++;
                while (index < source.length()
                        && (Character.isDigit(source.charAt(index))
                                || source.charAt(index) == '.')) {
                    index++;
                }
                var text = source.substring(start, index);
                try {
                    tokens.add(new Token(Kind.NUMBER, text, Long.parseLong(text)));
                } catch (NumberFormatException exception) {
                    try {
                        tokens.add(new Token(Kind.NUMBER, text, Double.parseDouble(text)));
                    } catch (NumberFormatException invalid) {
                        throw new ExpressionException("Invalid number: " + text);
                    }
                }
                continue;
            }
            if (ch == '\'' || ch == '"') {
                var quote = ch;
                index++;
                var builder = new StringBuilder();
                var closed = false;
                while (index < source.length()) {
                    var next = source.charAt(index++);
                    if (next == quote) {
                        closed = true;
                        break;
                    }
                    if (next == '\\' && index < source.length()) {
                        var escaped = source.charAt(index++);
                        builder.append(
                                switch (escaped) {
                                    case 'n' -> '\n';
                                    case 't' -> '\t';
                                    case 'r' -> '\r';
                                    default -> escaped;
                                });
                    } else {
                        builder.append(next);
                    }
                }
                if (!closed) {
                    throw new ExpressionException("Unterminated string.");
                }
                tokens.add(new Token(Kind.STRING, builder.toString(), builder.toString()));
                continue;
            }
            var two = index + 1 < source.length() ? source.substring(index, index + 2) : "";
            if (List.of("==", "!=", "<=", ">=").contains(two)) {
                tokens.add(new Token(Kind.OP, two, null));
                index += 2;
                continue;
            }
            if ("<>().".indexOf(ch) >= 0) {
                tokens.add(new Token(Kind.OP, String.valueOf(ch), null));
                index++;
                continue;
            }
            throw new ExpressionException("Unexpected character '" + ch + "'.");
        }
        tokens.add(new Token(Kind.EOF, "", null));
        return tokens;
    }

    private static boolean isKeyword(String text) {
        return text.equals("and") || text.equals("or") || text.equals("not")
                || text.equals("true") || text.equals("false") || text.equals("null");
    }

    private enum Kind {
        IDENT,
        NUMBER,
        STRING,
        OP,
        EOF
    }

    private record Token(Kind kind, String text, Object value) {}

    private sealed interface Expr permits Literal, Variable, Not, And, Or, Binary {}

    private record Literal(Object value) implements Expr {}

    private record Variable(String path) implements Expr {}

    private record Not(Expr value) implements Expr {}

    private record And(Expr left, Expr right) implements Expr {}

    private record Or(Expr left, Expr right) implements Expr {}

    private record Binary(String operator, Expr left, Expr right) implements Expr {}

    private static final class Parser {
        private final List<Token> tokens;
        private int index;

        Parser(List<Token> tokens) {
            this.tokens = tokens;
        }

        Expr parseOr() {
            var left = parseAnd();
            while (match("or")) {
                left = new Or(left, parseAnd());
            }
            return left;
        }

        Expr parseAnd() {
            var left = parseNot();
            while (match("and")) {
                left = new And(left, parseNot());
            }
            return left;
        }

        Expr parseNot() {
            if (match("not")) {
                return new Not(parseNot());
            }
            return parseComparison();
        }

        Expr parseComparison() {
            var left = parsePrimary();
            if (peek().kind() == Kind.OP
                    && List.of("==", "!=", "<", "<=", ">", ">=").contains(peek().text())) {
                var operator = advance().text();
                return new Binary(operator, left, parsePrimary());
            }
            return left;
        }

        Expr parsePrimary() {
            var token = advance();
            return switch (token.kind()) {
                case NUMBER, STRING -> new Literal(token.value());
                case IDENT -> switch (token.text()) {
                    case "true" -> new Literal(Boolean.TRUE);
                    case "false" -> new Literal(Boolean.FALSE);
                    case "null" -> new Literal(null);
                    default -> parseVariable(token.text());
                };
                case OP -> {
                    if (!token.text().equals("(")) {
                        throw new ExpressionException("Unexpected token: " + token.text());
                    }
                    var value = parseOr();
                    expect(")");
                    yield value;
                }
                case EOF -> throw new ExpressionException("Unexpected end of expression.");
            };
        }

        Expr parseVariable(String first) {
            var path = new StringBuilder(first);
            while (peek().kind() == Kind.OP && peek().text().equals(".")) {
                advance();
                var next = advance();
                if (next.kind() != Kind.IDENT) {
                    throw new ExpressionException("Expected a property name after '.'.");
                }
                path.append('.').append(next.text());
            }
            return new Variable(path.toString());
        }

        boolean match(String text) {
            if (peek().text().equals(text)) {
                index++;
                return true;
            }
            return false;
        }

        void expect(String text) {
            var token = advance();
            if (!token.text().equals(text)) {
                throw new ExpressionException("Expected '" + text + "'.");
            }
        }

        void expectEnd() {
            if (peek().kind() != Kind.EOF) {
                throw new ExpressionException("Unexpected token: " + peek().text());
            }
        }

        Token peek() {
            return tokens.get(index);
        }

        Token advance() {
            return tokens.get(index++);
        }
    }

    public static final class ExpressionException extends RuntimeException {
        public ExpressionException(String message) {
            super(message);
        }
    }
}
