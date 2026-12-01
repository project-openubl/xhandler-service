package io.github.projectopenubl.xhandler.models;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Exporters and their exports (pulpcore's Exporter and Export): a named exporter of the domain,
 * whose exports each hold a full export of the domain. Every method joins the caller's transaction,
 * which entered the domain.
 */
public interface ExporterProvider {

    record Exporter(UUID id, UUID domainId, String name, Instant createdAt, Instant updatedAt) {}

    /**
     * An export; {@code parts} as stored (JSON text, with storage keys, null while being built),
     * {@code taskId} the task that builds it.
     */
    record Export(UUID id, UUID exporterId, String status, String parts, Integer documents, String detail, UUID taskId, Instant createdAt,
            Instant doneAt) {}

    List<Exporter> list(Map<String, String> filters, String ordering, int limit, int offset);

    long count(Map<String, String> filters);

    Optional<Exporter> get(UUID id);

    /** False when the domain already has an exporter of that name. */
    boolean add(UUID id, UUID domainId, String name);

    /** False when the domain already has another exporter of that name. */
    boolean rename(UUID id, String name);

    /** Deletes the exporter and its exports' rows (their files become orphans). */
    void delete(UUID id);

    /** The exporter's exports matching the base filters ({@code xh_id__in}, {@code prn__in}, {@code xh_href__in}, {@code q}). */
    List<Export> listExports(UUID exporterId, io.github.projectopenubl.xhandler.models.jpa.filters.ListQuery query, int limit, int offset);

    long countExports(UUID exporterId, io.github.projectopenubl.xhandler.models.jpa.filters.ListQuery query);

    Optional<Export> getExport(UUID exporterId, UUID exportId);

    /** The exporter's latest export that finished. */
    Optional<Export> lastExport(UUID exporterId);

    void addExport(UUID id, UUID domainId, UUID exporterId, String requestedBy);

    void setExportTask(UUID id, UUID taskId);

    boolean deleteExport(UUID exporterId, UUID exportId);
}
