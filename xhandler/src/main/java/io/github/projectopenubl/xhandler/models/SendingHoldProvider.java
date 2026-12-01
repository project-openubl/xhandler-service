package io.github.projectopenubl.xhandler.models;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Pauses of the sending to SUNAT: one for the whole domain ({@code companyId} null) or one per
 * company. Every method joins the caller's transaction, which entered the domain.
 */
public interface SendingHoldProvider {

    record Hold(UUID id, UUID domainId, UUID companyId, String createdBy, Instant createdAt, Instant updatedAt) {}

    /** A page of holds matching pulp-style {@code filters} ({@code company}, {@code xh_id__in}, {@code prn__in}, {@code q}…). */
    List<Hold> list(Map<String, String> filters, String ordering, int limit, int offset);

    long count(Map<String, String> filters);

    Optional<Hold> get(UUID id);

    /** False when a hold of that scope already exists. */
    boolean add(UUID id, UUID domainId, UUID companyId, String createdBy);

    boolean delete(UUID id);
}
