package io.github.projectopenubl.xhandler.models.jpa;

import io.github.projectopenubl.xhandler.models.MaintenanceProvider;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import java.time.LocalDate;

@ApplicationScoped
@Transactional(Transactional.TxType.MANDATORY)
public class JpaMaintenanceProvider implements MaintenanceProvider {

    private final EntityManager em;

    public JpaMaintenanceProvider(EntityManager em) {
        this.em = em;
    }

    @Override
    public void ensurePartitions(LocalDate day) {
        em.createNativeQuery("SELECT xhandler.ensure_partitions(:day)").setParameter("day", day).getSingleResult();
    }

    @Override
    public int purgeIdempotencyKeys() {
        return ((Number) em.createNativeQuery("SELECT xhandler.purge_idempotency_keys(interval '24 hours')").getSingleResult()).intValue();
    }

    @Override
    public int purgeDeletedDrafts(int days, int limit) {
        return ((Number) em.createNativeQuery("SELECT xhandler.purge_deleted_drafts(:days, :limit)")
                .setParameter("days", days).setParameter("limit", limit).getSingleResult()).intValue();
    }
}
