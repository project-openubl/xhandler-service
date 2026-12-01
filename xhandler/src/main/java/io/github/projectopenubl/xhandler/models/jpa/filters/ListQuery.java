package io.github.projectopenubl.xhandler.models.jpa.filters;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;

/**
 * pulpcore's BaseFilterSet on a list: the filters a request sent (each {@code key=value}, {@code q}
 * included) and its {@code ordering}. A provider turns the filters into SQL with its own terms (the
 * model's filterset plus the base {@code xh_id__in}/{@code prn__in}).
 */
public record ListQuery(Map<String, String> filters, String ordering) {

    public static final ListQuery NONE = new ListQuery(Map.of(), null);

    /** The WHERE clause of the filters ({@code TRUE} for none); {@code term} compiles one filter and throws a 400 for an unknown one. */
    public String where(Sql.Params params, BiFunction<String, String, String> term) {
        List<String> clauses = new ArrayList<>();
        filters.forEach((key, value) -> {
            if (value == null) {
                return;
            }
            clauses.add("q".equals(key) ? QueryExpression.toSql(value, term) : term.apply(key, value));
        });
        return clauses.isEmpty() ? "TRUE" : String.join(" AND ", clauses);
    }

    /** {@code ORDER BY} for {@link #ordering()}, with pulp's stable tiebreak. */
    public String orderBy(Map<String, String> columns, String defaultOrdering, String tiebreak) {
        return Filters.ordering(ordering, columns, defaultOrdering, tiebreak);
    }
}
