package io.github.projectopenubl.xhandler.models;

import java.time.Instant;
import java.util.UUID;

/**
 * A role given to a user or group (pulpcore's UserRole/GroupRole): globally, on a domain
 * ({@code domainId}) or on one object ({@code contentType}, {@code objectId}).
 */
public record RoleAssignmentModel(
        UUID id,
        UUID principalId,
        UUID roleId,
        String roleName,
        String roleDescription,
        UUID domainId,
        String domainName,
        String contentType,
        String objectId,
        Instant createdAt) {}
