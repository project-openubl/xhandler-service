package io.github.projectopenubl.xhandler.representations.idm;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

@Schema(name = "RoleRequest")
public record RoleRequestRepresentation(
        @Schema(required = true, maxLength = 128, description = "Nombre único; el prefijo `xhandler.` es de los roles incorporados.")
        @NotBlank @Size(max = 128) String name,
        @Size(max = 500) String description,
        @Schema(required = true, description = "Códigos de permiso `xhandler.*` (ver `GET /api/v1/permissions`).") @NotNull List<String> permissions) {}
