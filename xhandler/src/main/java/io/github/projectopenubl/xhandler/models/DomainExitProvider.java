package io.github.projectopenubl.xhandler.models;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * A domain's exports, and its deletion (DESIGN.md §13). Every method joins the caller's
 * transaction, which entered the domain (except the deletion, a SECURITY DEFINER function).
 */
public interface DomainExitProvider {

    /** A document to export; the values other than ids, timestamp and storage keys are as read from the database. */
    record ExportDocumentRow(UUID id, Object ruc, Object sunatEnv, Object tipoComprobante, Object serie, Object numero, Object fechaEmision,
            Object status, Object sunatCode, Object moneda, Object total, Object customerTipo, Object customerNumero, Instant createdAt,
            String xmlRef, String cdrRef) {}

    /** A reception to export; the values other than the id and storage keys are as read from the database. */
    record ExportReceptionRow(UUID id, Object ruc, Object supplierRuc, Object tipoComprobante, Object serie, Object numero, Object fechaEmision,
            Object validityState, String xmlRef, String pdfRef, String cdrRef) {}

    void markExportDone(UUID id, String partsJson, int documents);

    void markExportFailed(UUID id, String detail);


    /** Every storage key the domain's rows reference ({@code domain_file_refs}). */
    List<String> getDomainFileRefs(UUID domainId);

    /** A deletion whose job is gone: a deleting domain ({@code companyId} null) or a deleted company. */
    record PendingDeletion(UUID domainId, UUID companyId) {}

    /** Deletions to enqueue again ({@code pending_deletions}), across domains. */
    List<PendingDeletion> getPendingDeletions();





    /** A page of documents after ({@code afterCreated}, {@code afterId}), by creation. */
    List<ExportDocumentRow> getExportDocuments(Instant afterCreated, UUID afterId, int limit);

    /** A page of receptions after {@code afterId}, by id. */
    List<ExportReceptionRow> getExportReceptions(UUID afterId, int limit);


    /** Deletes every row of a deleting domain, the domain row included; returns the counts as JSON text. */
    String purgeDomain(UUID domainId);

    /** Whether the domain still has companies (they keep it, as pulp's PROTECT foreign keys). */
    boolean hasCompanies(UUID domainId);
}
