package io.github.projectopenubl.xhandler.models;

import java.time.Instant;

public interface DomainModel extends Model {

    /** The slug in API paths (DESIGN.md §6): unique, {@code [-a-zA-Z0-9_]}, at most 50 characters; can change. */
    String getName();

    void setName(String name);

    /** Free text shown next to the name (a company or team name); may be null. */
    String getDescription();

    void setDescription(String description);

    String getStatus();

    void setStatus(String status);

    int getRetentionYears();

    void setRetentionYears(int retentionYears);

    boolean isAuditHold();

    void setAuditHold(boolean auditHold);

    String getCreatedBy();

    void setCreatedBy(String createdBy);

    /** Holds SUNAT attempts for all its documents (DESIGN.md §24.1) */
    boolean isSendingPaused();

    void setSendingPaused(boolean sendingPaused);

    /** Where domain notifications are emailed (DESIGN.md §26.6) */
    String getNotificationEmail();

    void setNotificationEmail(String notificationEmail);

    /** Exit (DESIGN.md §13): kept past the exit period instead of deleted */
    boolean isArchivePlan();

    void setArchivePlan(boolean archivePlan);

    Instant getExitRequestedAt();

    void setExitRequestedAt(Instant exitRequestedAt);

    Instant getDeleteAfter();

    void setDeleteAfter(Instant deleteAfter);

    Instant getCreatedAt();

    void setCreatedAt(Instant createdAt);

    Instant getUpdatedAt();

    void setUpdatedAt(Instant updatedAt);

    Instant getDeletedAt();

    void setDeletedAt(Instant deletedAt);
}
