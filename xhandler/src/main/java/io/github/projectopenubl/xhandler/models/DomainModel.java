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

    String getCreatedBy();

    void setCreatedBy(String createdBy);

    /** Holds SUNAT attempts for all its documents (DESIGN.md §24.1) */
    boolean isSendingPaused();

    void setSendingPaused(boolean sendingPaused);

    /** Where domain notifications are emailed (DESIGN.md §26.6) */
    String getNotificationEmail();

    void setNotificationEmail(String notificationEmail);

    Instant getCreatedAt();

    void setCreatedAt(Instant createdAt);

    Instant getUpdatedAt();

    void setUpdatedAt(Instant updatedAt);

    Instant getDeletedAt();

    void setDeletedAt(Instant deletedAt);

    /** pulpcore's redirect_to_object_storage: downloads of a domain's own bucket go straight to it. */
    boolean isRedirectToObjectStorage();

    void setRedirectToObjectStorage(boolean redirectToObjectStorage);

    /** pulpcore's pulp_labels. */
    java.util.Map<String, String> getLabels();

    void setLabels(java.util.Map<String, String> labels);
}
