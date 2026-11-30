package io.github.projectopenubl.xhandler.models;

import java.time.Instant;
import java.util.UUID;

/**
 * A user mirrored from Keycloak (DESIGN.md §6): a person ({@code kind=user}, subject = token
 * {@code sub}) or a machine client ({@code kind=client}, subject = client id).
 */
public record UserModel(
        UUID id,
        String kind,
        String subject,
        String username,
        String email,
        String firstName,
        String lastName,
        boolean active,
        Instant dateJoined,
        Instant lastLogin) {}
