package io.github.projectopenubl.xhandler.models;

import java.time.LocalDate;

/**
 * Platform maintenance (partitions, purges) through SECURITY DEFINER functions; every
 * method joins the caller's transaction.
 */
public interface MaintenanceProvider {

    /** Creates the partitions of document and document_event that {@code day} needs. */
    void ensurePartitions(LocalDate day);

    /** Deletes idempotency keys older than 24 hours; returns how many. */
    int purgeIdempotencyKeys();

    /** Deletes at most {@code limit} drafts soft-deleted more than {@code days} days ago; returns how many. */
    int purgeDeletedDrafts(int days, int limit);
}
