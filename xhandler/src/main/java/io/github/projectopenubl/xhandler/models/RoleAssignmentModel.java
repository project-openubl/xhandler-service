package io.github.projectopenubl.xhandler.models;

import java.time.Instant;
import java.util.UUID;

/** A role given to a user or group on one domain, or on every domain ({@code domainId} null). */
public record RoleAssignmentModel(
        UUID id,
        UUID principalId,
        UUID roleId,
        String roleName,
        String roleDescription,
        UUID domainId,
        String domainName,
        Instant createdAt) {}
