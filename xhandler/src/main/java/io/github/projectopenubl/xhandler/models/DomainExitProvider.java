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

    /** A row of {@code domain_export}; {@code parts} as stored (JSON text, with storage keys). */
    record ExportRow(UUID id, String status, String parts, Integer documents, String detail, Instant createdAt, Instant doneAt) {}

    /** The {@code parts} column of an export that exists (JSON text, null while not done). */
    record ExportParts(String parts) {}

    /** A document to export; the values other than ids, timestamp and storage keys are as read from the database. */
    record ExportDocumentRow(UUID id, Object ruc, Object sunatEnv, Object tipoComprobante, Object serie, Object numero, Object fechaEmision,
            Object status, Object sunatCode, Object moneda, Object total, Object customerTipo, Object customerNumero, Instant createdAt,
            String xmlRef, String cdrRef) {}

    /** A reception to export; the values other than the id and storage keys are as read from the database. */
    record ExportReceptionRow(UUID id, Object ruc, Object supplierRuc, Object tipoComprobante, Object serie, Object numero, Object fechaEmision,
            Object validityState, String xmlRef, String pdfRef, String cdrRef) {}

    /** Whether an export is still being built. */
    boolean hasPendingExport();

    void addExport(UUID id, UUID domainId, String requestedBy);

    void setExportJob(UUID id, UUID jobId);

    /** Fails pending exports whose job died (failed or canceled); returns how many. */
    int failInterruptedExports();

    /** The 20 most recent exports. */
    List<UUID> getRecentExportIds();

    Optional<ExportRow> getExport(UUID id);

    Optional<ExportParts> getExportParts(UUID id);

    void markExportDone(UUID id, String partsJson, int documents);

    void markExportFailed(UUID id, String detail);


    /** Every storage key the domain's rows reference ({@code domain_file_refs}). */
    List<String> getDomainFileRefs(UUID domainId);

    /** A deletion whose job is gone: a deleting domain ({@code companyId} null) or a deleted company. */
    record PendingDeletion(UUID domainId, UUID companyId) {}

    /** Deletions to enqueue again ({@code pending_deletions}), across domains. */
    List<PendingDeletion> getPendingDeletions();

    /** Domains with a storage migration whose job is gone ({@code pending_migrations}), across domains. */
    List<UUID> getPendingMigrations();

    /** The domain is to be deleted: status deleting (a job deletes it). */
    void markForDeletion(UUID domainId);



    /** A page of documents after ({@code afterCreated}, {@code afterId}), by creation. */
    List<ExportDocumentRow> getExportDocuments(Instant afterCreated, UUID afterId, int limit);

    /** A page of receptions after {@code afterId}, by id. */
    List<ExportReceptionRow> getExportReceptions(UUID afterId, int limit);


    /** Deletes every row of a deleting domain, the domain row included; returns the counts as JSON text. */
    String purgeDomain(UUID domainId);
}
