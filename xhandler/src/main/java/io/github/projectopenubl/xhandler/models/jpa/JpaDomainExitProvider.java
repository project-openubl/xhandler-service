package io.github.projectopenubl.xhandler.models.jpa;

import io.github.projectopenubl.xhandler.models.DomainExitProvider;
import io.github.projectopenubl.xhandler.utils.Times;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@ApplicationScoped
@Transactional(Transactional.TxType.MANDATORY)
public class JpaDomainExitProvider implements DomainExitProvider {

    private final EntityManager em;

    public JpaDomainExitProvider(EntityManager em) {
        this.em = em;
    }

    @Override
    public void markExportDone(UUID id, String partsJson, int documents) {
        em.createNativeStatement("""
                        UPDATE xhandler.domain_export SET status = 'done', parts = cast(:p AS jsonb), documents = :n, done_at = now()
                        WHERE id = :id""").setParameter("p", partsJson).setParameter("n", documents).setParameter("id", id).execute();
    }

    @Override
    public void markExportFailed(UUID id, String detail) {
        em.createNativeStatement("UPDATE xhandler.domain_export SET status = 'failed', detail = :d, done_at = now() WHERE id = :id")
                .setParameter("d", detail).setParameter("id", id).execute();
    }

    @Override
    @SuppressWarnings("unchecked")
    public List<String> getDomainFileRefs(UUID domainId) {
        return em.createNativeQuery("SELECT * FROM xhandler.domain_file_refs(:t)").setParameter("t", domainId).getResultList();
    }

    @Override
    public List<PendingDeletion> getPendingDeletions() {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("SELECT domain_id, company_id FROM xhandler.pending_deletions()").getResultList();
        return rows.stream().map(r -> new PendingDeletion((UUID) r[0], (UUID) r[1])).toList();
    }



    @Override
    public List<ExportDocumentRow> getExportDocuments(Instant afterCreated, UUID afterId, int limit) {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("""
                        SELECT d.id, c.ruc, d.sunat_env, d.tipo_comprobante, d.serie, d.numero, d.fecha_emision, d.status, d.sunat_code,
                               d.moneda, d.total, d.customer_tipo, d.customer_numero, d.created_at,
                               (SELECT storage_key FROM xhandler.document_file f WHERE f.document_id = d.id AND f.kind = 'xml_signed'),
                               (SELECT storage_key FROM xhandler.document_file f WHERE f.document_id = d.id AND f.kind = 'cdr_zip')
                        FROM xhandler.document d JOIN xhandler.company c ON c.id = d.company_id
                        WHERE (d.created_at, d.id) > (:at, :id)
                        ORDER BY d.created_at, d.id LIMIT :n""")
                .setParameter("at", afterCreated).setParameter("id", afterId).setParameter("n", limit).getResultList();
        return rows.stream().map(r -> new ExportDocumentRow((UUID) r[0], r[1], r[2], r[3], r[4], r[5], r[6], r[7], r[8], r[9], r[10], r[11],
                r[12], Times.toInstant(r[13]), (String) r[14], (String) r[15])).toList();
    }

    @Override
    public List<ExportReceptionRow> getExportReceptions(UUID afterId, int limit) {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("""
                        SELECT r.id, c.ruc, r.supplier_ruc, r.tipo_comprobante, r.serie, r.numero, r.fecha_emision, r.validity_state,
                               r.xml_ref, r.pdf_ref, r.cdr_ref
                        FROM xhandler.reception r JOIN xhandler.company c ON c.id = r.company_id
                        WHERE r.id > :after ORDER BY r.id LIMIT :n""").setParameter("after", afterId).setParameter("n", limit)
                .getResultList();
        return rows.stream().map(r -> new ExportReceptionRow((UUID) r[0], r[1], r[2], r[3], r[4], r[5], r[6], r[7], (String) r[8],
                (String) r[9], (String) r[10])).toList();
    }

    @Override
    public boolean hasCompanies(UUID domainId) {
        return (Boolean) em.createNativeQuery("SELECT EXISTS (SELECT 1 FROM xhandler.company WHERE domain_id = :d AND deleted_at IS NULL)")
                .setParameter("d", domainId).getSingleResult();
    }

    @Override
    public String purgeDomain(UUID domainId) {
        return String.valueOf(em.createNativeQuery("SELECT cast(xhandler.purge_domain(:t) AS text)").setParameter("t", domainId)
                .getSingleResult());
    }
}
