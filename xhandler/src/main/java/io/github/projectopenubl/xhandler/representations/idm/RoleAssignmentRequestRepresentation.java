package io.github.projectopenubl.xhandler.representations.idm;

import jakarta.validation.constraints.NotBlank;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

@Schema(name = "RoleAssignmentRequest")
public record RoleAssignmentRequestRepresentation(
        @Schema(required = true, description = "Nombre del rol.") @NotBlank String role,
        @Schema(description = "Nombre del dominio; `null` u omitido: en todos los dominios.") String domain) {}
