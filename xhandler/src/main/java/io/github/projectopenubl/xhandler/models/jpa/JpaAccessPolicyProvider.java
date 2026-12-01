package io.github.projectopenubl.xhandler.models.jpa;

import io.github.projectopenubl.xhandler.models.AccessPolicyProvider;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import java.util.List;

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
