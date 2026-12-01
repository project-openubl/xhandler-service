package io.github.projectopenubl.xhandler.models.jpa;

import io.github.projectopenubl.xhandler.models.PlatformProvider;
import io.github.projectopenubl.xhandler.utils.Times;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@ApplicationScoped
@Transactional(Transactional.TxType.MANDATORY)
public class JpaPlatformProvider implements PlatformProvider {

    private final EntityManager em;

    public JpaPlatformProvider(EntityManager em) {
        this.em = em;
    }


    @Override
    public List<EndpointRow> getEndpoints() {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery(
                        "SELECT id, breaker_state, breaker_until, concurrency_cap, paused FROM xhandler.sunat_endpoint ORDER BY id")
                .getResultList();
        return rows.stream().map(JpaPlatformProvider::endpoint).toList();
    }

    @Override
    public EndpointRow getEndpoint(String id) {
        Object[] row = (Object[]) em.createNativeQuery(
                        "SELECT id, breaker_state, breaker_until, concurrency_cap, paused FROM xhandler.sunat_endpoint WHERE id = :id")
                .setParameter("id", id)
                .getSingleResult();
        return endpoint(row);
    }

    @Override
    public int setEndpointPaused(String id, boolean paused) {
        return updateEndpoint(id, "paused = " + paused);
    }

    @Override
    public int setEndpointConcurrencyCap(String id, int concurrencyCap) {
        return updateEndpoint(id, "concurrency_cap = " + concurrencyCap);
    }

    private int updateEndpoint(String id, String assignment) {
        return em.createNativeStatement("UPDATE xhandler.sunat_endpoint SET " + assignment + ", updated_at = now() WHERE id = :id")
                .setParameter("id", id)
                .execute();
    }

    @Override
    public List<MigrationRow> getMigrations() {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery(
                        "SELECT version, description, success, installed_on FROM xhandler.migration_history()").getResultList();
        return rows.stream().map(r -> new MigrationRow((String) r[0], (String) r[1], Boolean.TRUE.equals(r[2]), (LocalDateTime) r[3]))
                .toList();
    }


    @Override
    public int requeueStuckDocuments() {
        return ((Number) em.createNativeQuery("SELECT xhandler.requeue_stuck_documents()").getSingleResult()).intValue();
    }


    private static EndpointRow endpoint(Object[] r) {
        return new EndpointRow((String) r[0], (String) r[1], Times.toInstant(r[2]), ((Number) r[3]).intValue(), (Boolean) r[4]);
    }
}
