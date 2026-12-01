package io.github.projectopenubl.xhandler.representations.idm;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** A user mirrored from Keycloak (DESIGN.md §6). */
@Schema(name = "UserView")
public record UserRepresentation(
        @Schema(required = true) String xhHref,
        @Schema(required = true) String prn,
        @Schema(required = true) UUID id,
        @Schema(required = true, description = "`user` (persona) o `client` (cliente de máquina).") String kind,
        @Schema(required = true, description = "Nombre de usuario de Keycloak; `service-account-<cliente>` para clientes de máquina.") String username,
        String email,
        String firstName,
        String lastName,
        @Schema(required = true) boolean isActive,
        @Schema(required = true) Instant dateJoined,
        Instant lastLogin,
        @Schema(required = true) List<GroupRefRepresentation> groups,
        @Schema(description = "Asignaciones de roles directas del usuario, en cualquier alcance. Solo en el detalle"
                + " (`GET /users/{id}`); null en listas.") Long roleCount) {}
