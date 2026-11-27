package io.github.projectopenubl.xhandler.models;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Platform administration queries (DESIGN.md §15, §24.1): cross-domain lookups and platform-wide
 * tables. Every method joins the caller's transaction.
 */
public interface PlatformProvider {

    record EndpointRow(String id, String breakerState, Instant breakerUntil, int concurrencyCap, boolean paused) {}

    record MigrationRow(String version, String description, boolean success, LocalDateTime installedOn) {}

    record JobSummary(String name, String state, String worker, String error) {}

    /** A domain as the platform sees it: account metadata, not its documents. */
    record DomainRow(UUID id, String name, String description, String status, String createdBy, Instant createdAt, boolean sendingPaused, boolean auditHold, boolean archivePlan, Instant deleteAfter,
            long companies) {}

    /** The domain of a document, whichever domain it is (SECURITY DEFINER). */
    Optional<UUID> getDocumentDomain(UUID documentId);

    /** Domains of the whole platform, newest first, filtered by name, description or id prefix (SECURITY DEFINER). */
    List<DomainRow> getDomains(String query, int limit, int offset);

    /** One domain of the platform, deleted ones excluded (SECURITY DEFINER). */
    Optional<DomainRow> getDomain(UUID id);

    List<EndpointRow> getEndpoints();

    EndpointRow getEndpoint(String id);

    /** Returns the number of updated rows (0: unknown endpoint). */
    int setEndpointPaused(String id, boolean paused);

    /** Returns the number of updated rows (0: unknown endpoint). */
    int setEndpointConcurrencyCap(String id, int concurrencyCap);

    /** Cancels any job; the new state, or empty when it does not exist or already finished. */
    Optional<String> cancelJob(UUID id);

    List<MigrationRow> getMigrations();


    /** Makes due again the stuck non-definitive documents; returns how many. */
    int requeueStuckDocuments();

    Optional<JobSummary> getJobSummary(UUID id);

}
