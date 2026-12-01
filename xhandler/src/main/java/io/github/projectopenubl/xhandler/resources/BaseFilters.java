package io.github.projectopenubl.xhandler.resources;

import io.github.projectopenubl.xhandler.models.jpa.filters.ListQuery;
import java.util.LinkedHashMap;
import java.util.Map;

/** pulpcore's BaseFilterSet parameters every list takes: {@code xh_id__in}, {@code prn__in}, {@code xh_href__in}, {@code q}, {@code ordering}. */
public final class BaseFilters {

    private BaseFilters() {}

    /** {@code name, value, name, value…} as an ordered map that keeps nulls (absent filters). */
    public static Map<String, Object> own(Object... nameValues) {
        Map<String, Object> filters = new LinkedHashMap<>();
        for (int i = 0; i < nameValues.length; i += 2) {
            filters.put((String) nameValues[i], nameValues[i + 1]);
        }
        return filters;
    }

    /** A list's own filters ({@code name → value}, nulls ignored) plus the base ones. */
    public static ListQuery with(Map<String, ?> own, String ids, String prns, String hrefs, String q, String ordering) {
        Map<String, String> filters = new LinkedHashMap<>();
        own.forEach((k, v) -> filters.put(k, v == null ? null : String.valueOf(v)));
        filters.put("xh_id__in", ids);
        filters.put("prn__in", prns);
        filters.put("xh_href__in", hrefs);
        filters.put("q", q);
        return new ListQuery(filters, ordering);
    }

    public static ListQuery of(String ids, String prns, String hrefs, String q, String ordering) {
        Map<String, String> filters = new LinkedHashMap<>();
        filters.put("xh_id__in", ids);
        filters.put("prn__in", prns);
        filters.put("xh_href__in", hrefs);
        filters.put("q", q);
        return new ListQuery(filters, ordering);
    }
}
