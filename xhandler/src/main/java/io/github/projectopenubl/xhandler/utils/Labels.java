package io.github.projectopenubl.xhandler.utils;

import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * pulpcore's pulp_labels (DESIGN.md §6): its validator (keys of letters, digits, underscores,
 * spaces, hyphens and dots; values without parentheses) and its {@code pulp_label_select} filter
 * ({@code key}, {@code !key}, {@code key=value}, {@code key!=value}, {@code key~substring}, joined
 * by commas; {@code \,} is a literal comma).
 */
public final class Labels {

    private static final String KEY_CHARS = "[\\w .\\-]";
    private static final Pattern KEY = Pattern.compile("^" + KEY_CHARS + "+$", Pattern.UNICODE_CHARACTER_CLASS);
    private static final Pattern TERM = Pattern.compile("(!?" + KEY_CHARS + "+)(=|!=|~)?(.*)?", Pattern.UNICODE_CHARACTER_CLASS | Pattern.DOTALL);
    private static final Pattern TERM_SEPARATOR = Pattern.compile("(?<!\\\\),");

    private Labels() {}

    /** 422 unless every key and value follows pulpcore's rules. */
    public static Map<String, String> validate(Map<String, String> labels) {
        if (labels == null) {
            return Map.of();
        }
        labels.forEach(Labels::validate);
        return labels;
    }

    public static void validate(String key, String value) {
        if (key == null || !KEY.matcher(key).matches()) {
            throw ApiException.invalid("invalid_request", "La etiqueta '" + key
                    + "' tiene caracteres no válidos: solo letras, números, guiones bajos, espacios, guiones y puntos.", null);
        }
        if (value != null && (value.contains("(") || value.contains(")"))) {
            throw ApiException.invalid("invalid_request", "El valor de la etiqueta '" + key + "' no puede tener paréntesis.", null);
        }
    }

    /** Whether {@code labels} match every term of {@code select}; 422 for a malformed term. */
    public static boolean matches(Map<String, String> labels, String select) {
        if (select == null || select.isEmpty()) {
            return true;
        }
        for (String term : TERM_SEPARATOR.split(select, -1)) {
            Matcher m = TERM.matcher(term);
            if (!m.matches()) {
                throw ApiException.invalid("invalid_request", "Término de búsqueda no válido: '" + term + "'.", null);
            }
            String key = m.group(1);
            String op = m.group(2);
            String value = m.group(3) == null ? null : m.group(3).replace("\\,", ",");
            if (key.startsWith("!") && op != null) {
                throw ApiException.invalid("invalid_request", "No se puede usar un operador con '" + key + "'.", null);
            }
            boolean ok;
            if ("=".equals(op)) {
                ok = labels.containsKey(key) && java.util.Objects.equals(labels.get(key), value);
            } else if ("!=".equals(op)) {
                ok = labels.containsKey(key) && !java.util.Objects.equals(labels.get(key), value);
            } else if ("~".equals(op)) {
                String current = labels.get(key);
                ok = current != null && current.toLowerCase(java.util.Locale.ROOT).contains(value.toLowerCase(java.util.Locale.ROOT));
            } else if (key.startsWith("!")) {
                ok = !labels.containsKey(key.substring(1));
            } else {
                ok = labels.containsKey(key);
            }
            if (!ok) {
                return false;
            }
        }
        return true;
    }
}
