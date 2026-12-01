package io.github.projectopenubl.xhandler.models.jpa.filters;

import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * pulpcore's filter building blocks (filters.py, custom_filters.py) as SQL: name lookups
 * (NAME_FILTER_OPTIONS), id/href/PRN lists, the label selector and stable ordering.
 */
public final class Filters {

    /** pulp's NAME_FILTER_OPTIONS. */
    public static final List<String> NAME_LOOKUPS = List.of("", "__iexact", "__in", "__contains", "__icontains", "__startswith",
            "__istartswith", "__regex", "__iregex");

    private Filters() {}

    /** A lookup on a text column ({@code name}, {@code name__icontains}, …), or null if {@code lookup} isn't one. */
    public static String text(String column, String lookup, String value, Sql.Params params, String field) {
        return switch (lookup) {
            case "" -> column + " = " + params.add(value);
            case "__iexact" -> "lower(" + column + ") = lower(" + params.add(value) + ")";
            case "__in" -> column + " IN (" + params.addAll(csv(value)) + ")";
            case "__contains" -> "strpos(" + column + ", " + params.add(value) + ") > 0";
            case "__icontains" -> "strpos(lower(" + column + "), lower(" + params.add(value) + ")) > 0";
            case "__startswith" -> "left(" + column + ", length(" + params.add(value) + ")) = " + params.add(value);
            case "__istartswith" -> "lower(left(" + column + ", length(" + params.add(value) + "))) = lower(" + params.add(value) + ")";
            case "__regex" -> column + " ~ " + params.add(regex(value, field + lookup));
            case "__iregex" -> column + " ~* " + params.add(regex(value, field + lookup));
            default -> null;
        };
    }

    private static String regex(String value, String field) {
        try {
            Pattern.compile(value);
            return value;
        } catch (PatternSyntaxException e) {
            throw ApiException.field(field, "Expresión regular no válida.");
        }
    }

    public static List<String> csv(String value) {
        return value == null || value.isBlank() ? List.of() : Arrays.stream(value.split(",")).map(String::strip).filter(s -> !s.isEmpty()).toList();
    }

    /** {@code xh_id__in}: comma-separated UUIDs. */
    public static List<UUID> uuids(String value, String field) {
        List<UUID> ids = new ArrayList<>();
        for (String part : csv(value)) {
            try {
                ids.add(UUID.fromString(part));
            } catch (IllegalArgumentException e) {
                throw ApiException.field(field, "'" + part + "' no es un UUID válido.");
            }
        }
        return ids;
    }

    /** {@code prn__in}: PRNs of {@code model} ({@code prn:xhandler.domain:<uuid>}). */
    public static List<UUID> prns(String value, String model, String field) {
        List<UUID> ids = new ArrayList<>();
        for (String prn : csv(value)) {
            String prefix = "prn:" + model + ":";
            if (!prn.startsWith(prefix)) {
                throw ApiException.field(field, "PRN no válido: '" + prn + "'.");
            }
            ids.addAll(uuids(prn.substring(prefix.length()), field));
        }
        return ids;
    }

    /** {@code xh_href__in}: hrefs (or PRNs) of the objects; the id is the last path segment. */
    public static List<UUID> hrefs(String value, String model, String field) {
        List<UUID> ids = new ArrayList<>();
        for (String href : csv(value)) {
            if (href.startsWith("prn:")) {
                ids.addAll(prns(href, model, field));
                continue;
            }
            String path = href.endsWith("/") ? href.substring(0, href.length() - 1) : href;
            ids.addAll(uuids(path.substring(path.lastIndexOf('/') + 1), field));
        }
        return ids;
    }

    public static String inIds(String column, List<UUID> ids, Sql.Params params) {
        return ids.isEmpty() ? "FALSE" : column + " IN (" + params.addAll(ids) + ")";
    }

    /**
     * pulp's LabelFilter on a jsonb column: comma-separated {@code key}, {@code !key},
     * {@code key=value}, {@code key!=value}, {@code key~value} terms ({@code \,} escapes a comma).
     */
    public static String labels(String column, String select, Sql.Params params, String field) {
        List<String> clauses = new ArrayList<>();
        for (String raw : select.split("(?<!\\\\),")) {
            String term = raw.replace("\\,", ",").strip();
            if (term.isEmpty()) {
                continue;
            }
            java.util.regex.Matcher m = Pattern.compile("^(!?)([\\w .\\-]+)(=|!=|~)?(.*)$").matcher(term);
            if (!m.matches() || m.group(3) == null && !m.group(4).isEmpty()) {
                throw ApiException.field(field, "Término de búsqueda no válido: '" + term + "'.");
            }
            boolean negated = !m.group(1).isEmpty();
            String key = m.group(2).strip();
            String op = m.group(3);
            if (negated && op != null) {
                throw ApiException.field(field, "No puede usar un operador con '" + term + "'.");
            }
            String k = params.add(key);
            if (op == null) {
                // jsonb_exists, not the ? operator: native queries read ? as a parameter
                clauses.add((negated ? "NOT " : "") + "jsonb_exists(" + column + ", " + k + ")");
            } else {
                String v = params.add(m.group(4));
                clauses.add(switch (op) {
                    case "=" -> "(" + column + " ->> " + k + ") = " + v;
                    case "!=" -> "(jsonb_exists(" + column + ", " + k + ") AND (" + column + " ->> " + k + ") <> " + v + ")";
                    default -> "strpos(lower(" + column + " ->> " + k + "), lower(" + v + ")) > 0";
                });
            }
        }
        return clauses.isEmpty() ? "TRUE" : String.join(" AND ", clauses);
    }

    /**
     * pulp's ordering filter with StableOrderingFilter: comma-separated fields of {@code columns},
     * {@code -} for descending, always ending with {@code tiebreak}. An unknown field is a 400.
     */
    public static String ordering(String ordering, Map<String, String> columns, String defaultOrdering, String tiebreak) {
        List<String> fields = csv(ordering == null || ordering.isBlank() ? defaultOrdering : ordering);
        List<String> parts = new ArrayList<>();
        for (String field : fields) {
            boolean descending = field.startsWith("-");
            String key = descending ? field.substring(1) : field;
            String column = columns.get(key);
            if (column == null) {
                throw ApiException.field("ordering", "Seleccione una opción válida. " + field + " no es una de las opciones disponibles.");
            }
            parts.add(column + (descending ? " DESC" : " ASC"));
        }
        parts.add(tiebreak);
        return String.join(", ", parts);
    }
}
