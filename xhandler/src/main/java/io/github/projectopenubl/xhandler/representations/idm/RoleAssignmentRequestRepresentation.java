package io.github.projectopenubl.xhandler.representations.idm;

import jakarta.validation.constraints.NotBlank;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** pulpcore's role assignment input: a role, and an object or a domain (or neither: global). */
@Schema(name = "RoleAssignmentRequest")
public record RoleAssignmentRequestRepresentation(
        @Schema(required = true, description = "Nombre del rol.") @NotBlank String role,
        @Schema(description = "href del objeto; `null`: global o en un dominio.") String contentObject,
        @Schema(description = "PRN del objeto, en lugar de su href.") String contentObjectPrn,
        @Schema(description = "href (o PRN) del dominio; excluyente con el objeto.") String domain) {}
