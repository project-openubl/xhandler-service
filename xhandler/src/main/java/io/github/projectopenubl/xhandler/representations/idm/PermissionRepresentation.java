package io.github.projectopenubl.xhandler.representations.idm;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

@Schema(name = "PermissionView")
public record PermissionRepresentation(
        @Schema(required = true) String codename,
        @Schema(required = true) String description,
        @Schema(required = true, enumeration = {"domain", "global"},
                description = "`domain`: vale en un dominio (o en todos con una asignación global); `global`: usuarios, grupos y roles.")
        String scope) {}
