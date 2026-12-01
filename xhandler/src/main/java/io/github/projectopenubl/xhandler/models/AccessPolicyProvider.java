package io.github.projectopenubl.xhandler.models;

import java.util.List;

/** Storage of the {@code access_policy} rows (global); every method joins the caller's transaction. */
public interface AccessPolicyProvider {

    /** A stored policy: its JSON parts as text and whether an administrator customized it. */
    record PolicyRow(String viewsetName, String statements, String creationHooks, String querysetScoping, boolean customized) {}

    List<PolicyRow> getPolicies();

    /** Inserts or replaces the policy unless it is customized; returns whether it changed. */
    boolean syncDefault(String viewsetName, String statements, String creationHooks, String querysetScoping);

    /** Serializes policy syncs across pods until the transaction ends. */
    void lock();
}
