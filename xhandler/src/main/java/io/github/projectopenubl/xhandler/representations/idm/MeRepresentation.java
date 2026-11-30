package io.github.projectopenubl.xhandler.representations.idm;

import java.util.List;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** The caller (DESIGN.md §6): their user, whether they are a platform administrator and their global permissions. */
@Schema(name = "MeView")
public record MeRepresentation(
        @Schema(required = true) UUID id,
        @Schema(required = true) String username,
        String email,
        String firstName,
        String lastName,
        @Schema(required = true, description = "Rol de Keycloak `platform-admin`: administra usuarios, grupos y roles.") boolean isPlatformAdmin,
        @Schema(required = true, description = "Permisos globales (asignaciones sin dominio).") List<String> permissions) {}
