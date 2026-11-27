package io.github.projectopenubl.xhandler.models;

import java.time.Instant;
import java.util.UUID;

public interface DomainMemberModel extends Model {

    UUID getDomainId();

    void setDomainId(UUID domainId);

    /** user or client */
    String getKind();

    void setKind(String kind);

    String getSubject();

    void setSubject(String subject);

    String getRole();

    void setRole(String role);

    Instant getCreatedAt();

    void setCreatedAt(Instant createdAt);

    Instant getUpdatedAt();

    void setUpdatedAt(Instant updatedAt);
}
