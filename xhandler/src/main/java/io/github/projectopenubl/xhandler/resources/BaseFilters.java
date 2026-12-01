package io.github.projectopenubl.xhandler.resources;

import io.github.projectopenubl.xhandler.models.jpa.filters.ListQuery;
import java.util.LinkedHashMap;
import java.util.Map;

/** pulpcore's BaseFilterSet parameters every list takes: {@code xh_id__in}, {@code prn__in}, {@code xh_href__in}, {@code q}, {@code ordering}. */
public final class BaseFilters {

    private BaseFilters() {}

    public static ListQuery of(String ids, String prns, String hrefs, String q, String ordering) {
        Map<String, String> filters = new LinkedHashMap<>();
        filters.put("xh_id__in", ids);
        filters.put("prn__in", prns);
        filters.put("xh_href__in", hrefs);
        filters.put("q", q);
        return new ListQuery(filters, ordering);
    }
}
