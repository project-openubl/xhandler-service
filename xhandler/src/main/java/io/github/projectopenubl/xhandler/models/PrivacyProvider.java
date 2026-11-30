package io.github.projectopenubl.xhandler.models;

import java.util.UUID;

/**
 * Domain lifecycle flags platform admins set (DESIGN.md §13): tax-audit hold, archive plan and
 * exit. Every method joins the caller's transaction, which entered the domain.
 */
public interface PrivacyProvider {

    /** Sets the domain's tax-audit hold; returns the rows changed (0: unknown or deleted domain). */
    int setAuditHold(UUID domainId, boolean value);

    /** Sets the domain's archive plan; returns the rows changed (0: unknown or deleted domain). */
    int setArchivePlan(UUID domainId, boolean value);

    /** An exited domain without deletion date (it had the archive plan) gets one: the 2-year limit, at least 30 days away. */
    void scheduleExitedDomainDeletion(UUID domainId);

    /** Brings an exited, not yet deleted domain back to active; returns the rows changed. */
    int cancelExit(UUID domainId);
}
