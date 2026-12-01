package io.github.projectopenubl.xhandler.representations.idm;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** A permission of the catalog and the model it is about (its content type, as pulp's permissions). */
@Schema(name = "PermissionView")
public record PermissionRepresentation(
        @Schema(required = true) String codename,
        @Schema(required = true) String description,
        @Schema(required = true, description = "El modelo del permiso: `domain`, `company`, `document`, `task`, `group`, …") String contentType) {}
