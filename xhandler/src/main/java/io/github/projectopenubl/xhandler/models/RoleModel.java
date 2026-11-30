package io.github.projectopenubl.xhandler.models;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** A named set of permission codenames; locked roles are built in (DESIGN.md §6). */
public record RoleModel(
        UUID id,
        String name,
        String description,
        boolean locked,
        Instant createdAt,
        Instant updatedAt,
        List<String> permissions) {}
