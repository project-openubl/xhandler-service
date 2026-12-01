package io.github.projectopenubl.xhandler.models.jpa.filters;

import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;

/**
 * pulpcore's {@code q} filter (filters.py ExpressionFilterField): other filters combined with
 * {@code NOT}, {@code AND} and {@code OR} (that precedence, parentheses allowed), each term
 * {@code key=value} with a bare word or a quoted string, and a complexity of at most 8 (a term
 * counts 1, an operator 1 plus its operands). Errors are 400s on {@code q} with pulp's messages.
 */
public final class QueryExpression {

    /** pulp's slug key and word value ({@code alphanums + alphas8bit + ".,_-*"}). */
    private static final String KEY_START = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ";

    private record Node(String sql, int complexity) {}

    private final String text;
    private final BiFunction<String, String, String> term;
    private int pos;

    private QueryExpression(String text, BiFunction<String, String, String> term) {
        this.text = text;
        this.term = term;
    }

    /**
     * Parses {@code q} into a SQL boolean expression; {@code term} compiles one {@code key=value}
     * (throwing a 400 for an unknown filter) and binds its parameters.
     */
    public static String toSql(String q, BiFunction<String, String, String> term) {
        QueryExpression parser = new QueryExpression(q, term);
        Node node = parser.or();
        parser.skipSpaces();
        if (parser.pos != q.length()) {
            throw syntax();
        }
        if (node.complexity() > 8) {
            throw ApiException.field("q", "La expresión del filtro supera la complejidad permitida.");
        }
        return node.sql();
    }

    private Node or() {
        List<Node> parts = new ArrayList<>(List.of(and()));
        while (keyword("OR")) {
            parts.add(and());
        }
        return combine(parts, " OR ");
    }

    private Node and() {
        List<Node> parts = new ArrayList<>(List.of(not()));
        while (keyword("AND")) {
            parts.add(not());
        }
        return combine(parts, " AND ");
    }

    private Node not() {
        if (keyword("NOT")) {
            Node inner = not();
            return new Node("NOT (" + inner.sql() + ")", inner.complexity() + 1);
        }
        return atom();
    }

    private Node atom() {
        skipSpaces();
        if (pos < text.length() && text.charAt(pos) == '(') {
            pos++;
            Node inner = or();
            skipSpaces();
            if (pos >= text.length() || text.charAt(pos) != ')') {
                throw syntax();
            }
            pos++;
            // An operator's node is already parenthesized; a single term needs none
            return inner;
        }
        String key = key();
        skipSpaces();
        if (pos >= text.length() || text.charAt(pos) != '=') {
            throw syntax();
        }
        pos++;
        skipSpaces();
        String value = value();
        if ("q".equals(key)) {
            throw ApiException.field("q", "No puede usar 'q' en un filtro complejo.");
        }
        if ("ordering".equals(key)) {
            throw ApiException.field("q", "Un filtro de orden no se puede usar en un filtro complejo.");
        }
        return new Node(term.apply(key, value), 1);
    }

    private static Node combine(List<Node> parts, String op) {
        if (parts.size() == 1) {
            return parts.get(0);
        }
        return new Node("(" + String.join(op, parts.stream().map(Node::sql).toList()) + ")",
                parts.stream().mapToInt(Node::complexity).sum() + 1);
    }

    private String key() {
        skipSpaces();
        int start = pos;
        if (pos >= text.length() || KEY_START.indexOf(text.charAt(pos)) < 0) {
            throw syntax();
        }
        while (pos < text.length() && (Character.isLetterOrDigit(text.charAt(pos)) || text.charAt(pos) == '_')) {
            pos++;
        }
        return text.substring(start, pos);
    }

    private String value() {
        if (pos < text.length() && (text.charAt(pos) == '"' || text.charAt(pos) == '\'')) {
            char quote = text.charAt(pos++);
            StringBuilder value = new StringBuilder();
            while (pos < text.length() && text.charAt(pos) != quote) {
                if (text.charAt(pos) == '\\' && pos + 1 < text.length()) {
                    pos++;
                }
                value.append(text.charAt(pos++));
            }
            if (pos >= text.length()) {
                throw syntax();
            }
            pos++;
            return value.toString();
        }
        int start = pos;
        while (pos < text.length() && isWordChar(text.charAt(pos))) {
            pos++;
        }
        if (start == pos) {
            throw syntax();
        }
        return text.substring(start, pos);
    }

    private static boolean isWordChar(char c) {
        return Character.isLetterOrDigit(c) || ".,_-*".indexOf(c) >= 0 || (c >= 0xC0 && c <= 0xFF);
    }

    private boolean keyword(String word) {
        skipSpaces();
        int end = pos + word.length();
        if (text.startsWith(word, pos) && (end == text.length() || !isWordChar(text.charAt(end)) && text.charAt(end) != '=')) {
            pos = end;
            return true;
        }
        return false;
    }

    private void skipSpaces() {
        while (pos < text.length() && Character.isWhitespace(text.charAt(pos))) {
            pos++;
        }
    }

    private static ApiException syntax() {
        return ApiException.field("q", "Error de sintaxis en la expresión.");
    }
}
