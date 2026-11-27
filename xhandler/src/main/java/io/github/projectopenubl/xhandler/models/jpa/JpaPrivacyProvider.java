package io.github.projectopenubl.xhandler.models.jpa;

import io.github.projectopenubl.xhandler.models.PrivacyProvider;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import java.util.UUID;

@ApplicationScoped
@Transactional(Transactional.TxType.MANDATORY)
public class JpaPrivacyProvider implements PrivacyProvider {

    private final EntityManager em;

    public JpaPrivacyProvider(EntityManager em) {
        this.em = em;
    }

    @Override
    public int setAuditHold(UUID domainId, boolean value) {
        return updateDomain(domainId, "audit_hold = :v", value);
    }

    @Override
    public int setArchivePlan(UUID domainId, boolean value) {
        return updateDomain(domainId, "archive_plan = :v", value);
    }

    private int updateDomain(UUID domainId, String set, boolean value) {
        return em.createNativeStatement("UPDATE xhandler.domain SET " + set + ", updated_at = now() WHERE id = :id AND deleted_at IS NULL")
                .setParameter("v", value).setParameter("id", domainId).execute();
    }

    @Override
    public void scheduleExitedDomainDeletion(UUID domainId) {
        em.createNativeStatement("""
                        UPDATE xhandler.domain SET delete_after = greatest(exit_requested_at + interval '730 days', now() + interval '30 days')
                        WHERE id = :id AND status = 'exited' AND delete_after IS NULL AND deleted_at IS NULL""")
                .setParameter("id", domainId).execute();
    }

    @Override
    public int cancelExit(UUID domainId) {
        return em.createNativeStatement("""
                        UPDATE xhandler.domain SET exit_requested_at = NULL, delete_after = NULL, status = 'active', updated_at = now()
                        WHERE id = :id AND status = 'exited' AND deleted_at IS NULL""").setParameter("id", domainId).execute();
    }
}
