package io.github.projectopenubl.xhandler.models.jpa.filters;

import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * One list's pulpcore filterset as SQL (a {@code FilterSet} subclass in pulp): its fields with
 * their lookups, pulp's base filters ({@code xh_id__in}, {@code prn__in}, {@code xh_href__in},
 * {@code xh_created} date lookups) and its ordering fields. {@link ListQuery#where} compiles a
 * request's filters (and {@code q}) through {@link #term}; an unknown name is a 400.
 */
public final class FilterSet {

    /** Compiles one filter value to SQL, binding its parameters. */
    @FunctionalInterface
    public interface Term {
        String sql(String value, Sql.Params params);
    }

    private final String idColumn;
    private final String prnModel;
    private final Map<String, Term> terms = new LinkedHashMap<>();
    private final Map<String, String> ordering = new LinkedHashMap<>();

    private FilterSet(String idColumn, String prnModel) {
        this.idColumn = idColumn;
        this.prnModel = prnModel;
        terms.put("xh_id__in", (v, p) -> Filters.inIds(idColumn, Filters.uuids(v, "xh_id__in"), p));
        ordering.put("pk", idColumn);
    }

    /**
     * A filterset over rows whose pk is {@code idColumn}. {@code prnModel} ({@code xhandler.company})
     * enables {@code prn__in} and {@code xh_href__in}; null for models whose representation has no PRN yet.
     */
    public static FilterSet of(String idColumn, String prnModel) {
        FilterSet set = new FilterSet(idColumn, prnModel);
        if (prnModel != null) {
            set.terms.put("prn__in", (v, p) -> Filters.inIds(idColumn, Filters.prns(v, prnModel, "prn__in"), p));
            set.terms.put("xh_href__in", (v, p) -> Filters.inIds(idColumn, Filters.hrefs(v, prnModel, "xh_href__in"), p));
        }
        return set;
    }

    /** pulp's {@code pulp_created}/{@code pulp_last_updated}: date lookups and ordering. */
    public FilterSet timestamps(String createdColumn, String updatedColumn) {
        datetime("xh_created", createdColumn);
        ordering.put("xh_created", createdColumn);
        if (updatedColumn != null) {
            datetime("xh_last_updated", updatedColumn);
            ordering.put("xh_last_updated", updatedColumn);
        }
        return this;
    }

    /** A text field with pulp's NAME_FILTER_OPTIONS lookups. */
    public FilterSet text(String field, String column) {
        for (String lookup : Filters.NAME_LOOKUPS) {
            terms.put(field + lookup, (v, p) -> Filters.text(column, lookup, v, p, field));
        }
        return this;
    }

    /** An exact-match field ({@code status}, {@code kind}), with {@code __in}. */
    public FilterSet exact(String field, String column) {
        terms.put(field, (v, p) -> column + " = " + p.add(v));
        terms.put(field + "__in", (v, p) -> column + " IN (" + p.addAll(Filters.csv(v)) + ")");
        return this;
    }

    /** An exact-match uuid field ({@code company_id}). */
    public FilterSet uuid(String field, String column) {
        terms.put(field, (v, p) -> column + " = " + p.add(parseUuid(v, field)));
        return this;
    }

    /** A boolean field ({@code unread}). */
    public FilterSet bool(String field, String column) {
        terms.put(field, (v, p) -> column + " = " + p.add(Boolean.parseBoolean(v)));
        return this;
    }

    /** A date column with pulp's DATETIME_FILTER_OPTIONS ({@code exact, lt, lte, gt, gte, range, isnull}). */
    public FilterSet date(String field, String column) {
        lookups(field, column, true);
        return this;
    }

    /** A timestamp column with pulp's DATETIME_FILTER_OPTIONS. */
    public FilterSet datetime(String field, String column) {
        lookups(field, column, false);
        return this;
    }

    /** A filter of the model's own ({@code label}, {@code customer_nombre}). */
    public FilterSet custom(String field, Term term) {
        terms.put(field, term);
        return this;
    }

    /** A field the list can be ordered by ({@code ordering=field,-other}). */
    public FilterSet orderable(String field, String column) {
        ordering.put(field, column);
        return this;
    }

    /** The WHERE clause for {@code query}'s filters (and {@code q}). */
    public String where(ListQuery query, Sql.Params params) {
        return query.where(params, (key, value) -> term(key, value, params));
    }

    /** ORDER BY for {@code query}'s ordering ({@code defaultOrdering} when absent) with pulp's stable tiebreak. */
    public String orderBy(ListQuery query, String defaultOrdering, String tiebreak) {
        return query.orderBy(ordering, defaultOrdering, tiebreak);
    }

    String term(String key, String value, Sql.Params params) {
        Term term = terms.get(key);
        if (term == null) {
            throw ApiException.field("q", "El filtro '" + key + "' no existe.");
        }
        return term.sql(value, params);
    }

    private void lookups(String field, String column, boolean dateOnly) {
        terms.put(field, (v, p) -> column + " = " + p.add(parse(v, field, dateOnly)));
        terms.put(field + "__lt", (v, p) -> column + " < " + p.add(parse(v, field + "__lt", dateOnly)));
        terms.put(field + "__lte", (v, p) -> column + " <= " + p.add(parse(v, field + "__lte", dateOnly)));
        terms.put(field + "__gt", (v, p) -> column + " > " + p.add(parse(v, field + "__gt", dateOnly)));
        terms.put(field + "__gte", (v, p) -> column + " >= " + p.add(parse(v, field + "__gte", dateOnly)));
        terms.put(field + "__range", (v, p) -> {
            List<String> bounds = Filters.csv(v);
            if (bounds.size() != 2) {
                throw ApiException.field(field + "__range", "Indique dos valores separados por coma.");
            }
            return column + " BETWEEN " + p.add(parse(bounds.get(0), field + "__range", dateOnly)) + " AND "
                    + p.add(parse(bounds.get(1), field + "__range", dateOnly));
        });
        terms.put(field + "__isnull", (v, p) -> column + (Boolean.parseBoolean(v) ? " IS NULL" : " IS NOT NULL"));
    }

    private static Object parse(String value, String field, boolean dateOnly) {
        try {
            if (dateOnly || value.length() == 10) {
                LocalDate date = LocalDate.parse(value);
                return dateOnly ? date : date.atStartOfDay(java.time.ZoneOffset.UTC).toOffsetDateTime();
            }
            return OffsetDateTime.parse(value);
        } catch (DateTimeParseException e) {
            throw ApiException.field(field, "Ingrese una fecha/hora válida.");
        }
    }

    private static UUID parseUuid(String value, String field) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            throw ApiException.field(field, "'" + value + "' no es un UUID válido.");
        }
    }

    /** The id column (for the provider's base scope). */
    public String idColumn() {
        return idColumn;
    }

    public String prnModel() {
        return prnModel;
    }
}
