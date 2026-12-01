package io.github.projectopenubl.xhandler.models.jpa;

import io.github.projectopenubl.xhandler.models.SendingHoldProvider;
import io.github.projectopenubl.xhandler.models.jpa.filters.Filters;
import io.github.projectopenubl.xhandler.models.jpa.filters.QueryExpression;
import io.github.projectopenubl.xhandler.models.jpa.filters.Sql;
import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import io.github.projectopenubl.xhandler.utils.Times;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@ApplicationScoped
@Transactional(Transactional.TxType.MANDATORY)
public class JpaSendingHoldProvider implements SendingHoldProvider {

    private static final String COLUMNS = "id, domain_id, company_id, created_by, created_at, updated_at";

    /** Ordering fields (the model's fields and pk), as pulp's ordering filter. */
    private static final Map<String, String> ORDERING = Map.of("xh_created", "created_at", "xh_last_updated", "updated_at",
            "created_by", "created_by", "pk", "id");

    private final EntityManager em;

    public JpaSendingHoldProvider(EntityManager em) {
        this.em = em;
    }

    @Override
    public List<Hold> list(Map<String, String> filters, String ordering, int limit, int offset) {
        Sql.Params params = new Sql.Params();
        String where = where(filters, params);
        var query = em.createNativeQuery("SELECT " + COLUMNS + " FROM xhandler.sending_hold WHERE " + where + " ORDER BY "
                + Filters.ordering(ordering, ORDERING, "-xh_created", "created_at DESC, id DESC") + " LIMIT " + limit + " OFFSET " + offset);
        params.values().forEach(query::setParameter);
        @SuppressWarnings("unchecked")
        List<Object[]> rows = query.getResultList();
        return rows.stream().map(JpaSendingHoldProvider::hold).toList();
    }

    @Override
    public long count(Map<String, String> filters) {
        Sql.Params params = new Sql.Params();
        var query = em.createNativeQuery("SELECT count(*) FROM xhandler.sending_hold WHERE " + where(filters, params));
        params.values().forEach(query::setParameter);
        return ((Number) query.getSingleResult()).longValue();
    }

    @Override
    public Optional<Hold> get(UUID id) {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("SELECT " + COLUMNS + " FROM xhandler.sending_hold WHERE id = :id")
                .setParameter("id", id).getResultList();
        return rows.stream().map(JpaSendingHoldProvider::hold).findFirst();
    }

    @Override
    public boolean add(UUID id, UUID domainId, UUID companyId, String createdBy) {
        return em.createNativeStatement("""
                        INSERT INTO xhandler.sending_hold (id, domain_id, company_id, created_by) VALUES (:id, :d, :c, :by)
                        ON CONFLICT ON CONSTRAINT sending_hold_scope_key DO NOTHING""")
                .setParameter("id", id).setParameter("d", domainId).setParameter("c", companyId).setParameter("by", createdBy).execute() == 1;
    }

    @Override
    public boolean delete(UUID id) {
        return em.createNativeStatement("DELETE FROM xhandler.sending_hold WHERE id = :id").setParameter("id", id).execute() == 1;
    }

    private static String where(Map<String, String> filters, Sql.Params params) {
        List<String> clauses = new ArrayList<>();
        filters.forEach((key, value) -> {
            if (value == null) {
                return;
            }
            clauses.add("q".equals(key) ? QueryExpression.toSql(value, (k, v) -> term(k, v, params)) : term(key, value, params));
        });
        return clauses.isEmpty() ? "TRUE" : String.join(" AND ", clauses);
    }

    /** One filter of the sending-holds list (pulp's filterset), as SQL; an unknown one is a 400 on {@code q}. */
    private static String term(String key, String value, Sql.Params params) {
        return switch (key) {
            case "company" -> "null".equals(value) ? "company_id IS NULL"
                    : Filters.inIds("company_id", Filters.hrefs(value, "xhandler.company", key), params);
            case "company__isnull" -> Boolean.parseBoolean(value) ? "company_id IS NULL" : "company_id IS NOT NULL";
            case "xh_id__in" -> Filters.inIds("id", Filters.uuids(value, key), params);
            case "prn__in" -> Filters.inIds("id", Filters.prns(value, "xhandler.sendinghold", key), params);
            case "xh_href__in" -> Filters.inIds("id", Filters.hrefs(value, "xhandler.sendinghold", key), params);
            default -> throw ApiException.field("q", "El filtro '" + key + "' no existe.");
        };
    }

    private static Hold hold(Object[] r) {
        return new Hold((UUID) r[0], (UUID) r[1], (UUID) r[2], (String) r[3], Times.toInstant(r[4]), Times.toInstant(r[5]));
    }
}
