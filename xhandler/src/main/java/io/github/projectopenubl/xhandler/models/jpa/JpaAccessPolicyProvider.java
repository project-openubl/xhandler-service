package io.github.projectopenubl.xhandler.models.jpa;

import io.github.projectopenubl.xhandler.models.AccessPolicyProvider;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import io.github.projectopenubl.xhandler.models.jpa.filters.FilterSet;
import io.github.projectopenubl.xhandler.models.jpa.filters.ListQuery;
import io.github.projectopenubl.xhandler.models.jpa.filters.ListSql;
import io.github.projectopenubl.xhandler.models.jpa.filters.Sql;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@ApplicationScoped
@Transactional(Transactional.TxType.MANDATORY)
public class JpaAccessPolicyProvider implements AccessPolicyProvider {

    private final EntityManager em;

    public JpaAccessPolicyProvider(EntityManager em) {
        this.em = em;
    }

    @Override
    public List<PolicyRow> getPolicies() {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("""
                        SELECT viewset_name, CAST(statements AS text), CAST(creation_hooks AS text), CAST(queryset_scoping AS text), customized
                        FROM xhandler.access_policy""").getResultList();
        return rows.stream().map(r -> new PolicyRow((String) r[0], (String) r[1], (String) r[2], (String) r[3], Boolean.TRUE.equals(r[4])))
                .toList();
    }

    private static final FilterSet FILTERS = FilterSet.of("id", "xhandler.accesspolicy")
            .timestamps("created_at", "updated_at")
            .text("viewset_name", "viewset_name")
            .bool("customized", "customized")
            .orderable("viewset_name", "viewset_name")
            .orderable("customized", "customized");

    private static final String DETAIL = "SELECT id, viewset_name, CAST(statements AS text), CAST(creation_hooks AS text),"
            + " CAST(queryset_scoping AS text), customized, created_at, updated_at FROM xhandler.access_policy";

    @Override
    public Optional<PolicyDetail> getPolicy(UUID id) {
        return details(em.createNativeQuery(DETAIL + " WHERE id = :id").setParameter("id", id).getResultList()).stream().findFirst();
    }

    @Override
    public List<PolicyDetail> getPolicies(ListQuery query, int offset, int limit) {
        List<UUID> ids = ListSql.ids(em, "xhandler.access_policy", "TRUE", new Sql.Params(), FILTERS, query, "viewset_name", "id", offset, limit);
        if (ids.isEmpty()) {
            return List.of();
        }
        java.util.Map<UUID, PolicyDetail> byId = new java.util.HashMap<>();
        details(em.createNativeQuery(DETAIL + " WHERE id IN (:ids)").setParameter("ids", ids).getResultList())
                .forEach(d -> byId.put(d.id(), d));
        return ids.stream().map(byId::get).toList();
    }

    @Override
    public long countPolicies(ListQuery query) {
        return ListSql.count(em, "xhandler.access_policy", "TRUE", new Sql.Params(), FILTERS, query);
    }

    @Override
    public void updatePolicy(UUID id, String statements, String creationHooks, String querysetScoping, boolean customized) {
        em.createNativeStatement("""
                        UPDATE xhandler.access_policy SET statements = CAST(:s AS jsonb), creation_hooks = CAST(:h AS jsonb),
                               queryset_scoping = CAST(:q AS jsonb), customized = :c, updated_at = now()
                        WHERE id = :id""")
                .setParameter("s", statements).setParameter("h", creationHooks).setParameter("q", querysetScoping)
                .setParameter("c", customized).setParameter("id", id).execute();
    }

    @SuppressWarnings("unchecked")
    private static List<PolicyDetail> details(List<?> rows) {
        return ((List<Object[]>) rows).stream().map(r -> new PolicyDetail((UUID) r[0], (String) r[1], (String) r[2], (String) r[3],
                (String) r[4], Boolean.TRUE.equals(r[5]), instant(r[6]), instant(r[7]))).toList();
    }

    private static java.time.Instant instant(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof java.time.Instant i) {
            return i;
        }
        if (value instanceof java.time.OffsetDateTime o) {
            return o.toInstant();
        }
        return ((java.sql.Timestamp) value).toInstant();
    }

    @Override
    public boolean syncDefault(String viewsetName, String statements, String creationHooks, String querysetScoping) {
        return em.createNativeStatement("""
                        INSERT INTO xhandler.access_policy (viewset_name, statements, creation_hooks, queryset_scoping)
                        VALUES (:v, CAST(:s AS jsonb), CAST(:h AS jsonb), CAST(:q AS jsonb))
                        ON CONFLICT (viewset_name) DO UPDATE
                        SET statements = EXCLUDED.statements, creation_hooks = EXCLUDED.creation_hooks,
                            queryset_scoping = EXCLUDED.queryset_scoping, updated_at = now()
                        WHERE NOT xhandler.access_policy.customized
                          AND (xhandler.access_policy.statements, xhandler.access_policy.creation_hooks, xhandler.access_policy.queryset_scoping)
                              IS DISTINCT FROM (EXCLUDED.statements, EXCLUDED.creation_hooks, EXCLUDED.queryset_scoping)""")
                .setParameter("v", viewsetName).setParameter("s", statements).setParameter("h", creationHooks)
                .setParameter("q", querysetScoping).execute() == 1;
    }

    @Override
    public void lock() {
        em.createNativeQuery("SELECT pg_advisory_xact_lock(hashtext('xhandler.access_policy'))").getSingleResult();
    }
}
