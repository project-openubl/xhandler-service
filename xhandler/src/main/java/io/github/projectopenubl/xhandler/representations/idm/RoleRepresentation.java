package io.github.projectopenubl.xhandler.representations.idm;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

@Schema(name = "RoleView")
public record RoleRepresentation(
        @Schema(required = true) String xhHref,
        @Schema(required = true) String prn,
        @Schema(required = true) UUID id,
        @Schema(required = true) String name,
        String description,
        @Schema(required = true, description = "Códigos de permiso `xhandler.*`.") List<String> permissions,
        @Schema(required = true, description = "Rol incorporado: no se puede cambiar ni eliminar.") boolean locked,
        @Schema(required = true) Instant xhCreated,
        @Schema(required = true) Instant xhLastUpdated) {}
