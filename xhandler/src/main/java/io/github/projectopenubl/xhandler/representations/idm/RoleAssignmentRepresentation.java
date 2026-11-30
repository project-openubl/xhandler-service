package io.github.projectopenubl.xhandler.representations.idm;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** A role given to a user or group, on one domain or on all of them (pulpcore's UserRole/GroupRole). */
@Schema(name = "RoleAssignmentView")
public record RoleAssignmentRepresentation(
        @Schema(required = true) UUID id,
        @Schema(required = true) String role,
        String description,
        @Schema(required = true) List<String> permissions,
        @Schema(description = "Nombre del dominio; `null`: la asignación vale en todos los dominios.") String domain,
        @Schema(required = true) Instant createdAt) {}
