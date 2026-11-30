package io.github.projectopenubl.xhandler.models;

import java.time.Instant;
import java.util.UUID;

/** A named set of users that roles can be assigned to (DESIGN.md §6). */
public record GroupModel(UUID id, String name, Instant createdAt) {}
