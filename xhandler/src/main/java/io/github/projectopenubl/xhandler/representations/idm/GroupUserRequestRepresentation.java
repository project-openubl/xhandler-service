package io.github.projectopenubl.xhandler.representations.idm;

import jakarta.validation.constraints.NotBlank;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

@Schema(name = "GroupUserRequest")
public record GroupUserRequestRepresentation(
        @Schema(required = true, description = "Nombre de usuario; el usuario debe haber ingresado al menos una vez.") @NotBlank String username) {}
