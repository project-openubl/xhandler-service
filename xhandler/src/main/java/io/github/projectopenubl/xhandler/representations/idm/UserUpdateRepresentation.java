package io.github.projectopenubl.xhandler.representations.idm;

import jakarta.validation.constraints.NotNull;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

@Schema(name = "UserUpdate")
public record UserUpdateRepresentation(
        @Schema(required = true, description = "Un usuario desactivado no puede usar la API.") @NotNull Boolean isActive) {}
