package io.github.projectopenubl.xhandler.models;

import io.github.projectopenubl.xhandler.models.jpa.filters.ListQuery;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import java.util.List;

/** Storage of the {@code access_policy} rows (global); every method joins the caller's transaction. */
public interface AccessPolicyProvider {

    /** A stored policy: its JSON parts as text and whether an administrator customized it. */
    record PolicyRow(String viewsetName, String statements, String creationHooks, String querysetScoping, boolean customized) {}

    /** A stored policy as the API shows it (pulpcore's AccessPolicySerializer). */
    record PolicyDetail(UUID id, String viewsetName, String statements, String creationHooks, String querysetScoping, boolean customized,
            Instant created, Instant updated) {}

    List<PolicyRow> getPolicies();

    Optional<PolicyDetail> getPolicy(UUID id);

    /** A page of policies matching pulp's AccessPolicy filters ({@code viewset_name}, {@code customized}) and the base ones. */
    List<PolicyDetail> getPolicies(ListQuery query, int offset, int limit);

    long countPolicies(ListQuery query);

    /** Replaces a policy's parts; {@code customized} says whether it now differs from its default. */
    void updatePolicy(UUID id, String statements, String creationHooks, String querysetScoping, boolean customized);

    /** Inserts or replaces the policy unless it is customized; returns whether it changed. */
    boolean syncDefault(String viewsetName, String statements, String creationHooks, String querysetScoping);

    /** Serializes policy syncs across pods until the transaction ends. */
    void lock();
}
