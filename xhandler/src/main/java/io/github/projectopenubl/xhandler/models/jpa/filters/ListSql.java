package io.github.projectopenubl.xhandler.models.jpa.filters;

import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.UUID;

/**
 * A pulp-style list in SQL: the page of ids and the count of rows matching a list's scope and its
 * {@link FilterSet} (filters and {@code q}), ordered with pulp's stable tiebreak.
 */
public final class ListSql {

    private ListSql() {}

    /** The ids of a page: {@code SELECT <id> FROM <from> WHERE <scope> AND <filters> ORDER BY … LIMIT … OFFSET …}. */
    public static List<UUID> ids(EntityManager em, String from, String scope, Sql.Params scopeParams, FilterSet set, ListQuery query,
            String defaultOrdering, String tiebreak, int offset, int limit) {
        Sql.Params params = scopeParams;
        String where = "(" + scope + ") AND (" + set.where(query, params) + ")";
        var q = em.createNativeQuery("SELECT " + set.idColumn() + " FROM " + from + " WHERE " + where + " ORDER BY "
                + set.orderBy(query, defaultOrdering, tiebreak) + " LIMIT " + limit + " OFFSET " + offset);
        params.values().forEach(q::setParameter);
        @SuppressWarnings("unchecked")
        List<UUID> ids = q.getResultList();
        return ids;
    }

    /** The count of rows matching the scope and the filters. */
    public static long count(EntityManager em, String from, String scope, Sql.Params scopeParams, FilterSet set, ListQuery query) {
        Sql.Params params = scopeParams;
        var q = em.createNativeQuery("SELECT count(*) FROM " + from + " WHERE (" + scope + ") AND (" + set.where(query, params) + ")");
        params.values().forEach(q::setParameter);
        return ((Number) q.getSingleResult()).longValue();
    }
}
