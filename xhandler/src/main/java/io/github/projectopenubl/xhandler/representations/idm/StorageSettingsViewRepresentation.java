package io.github.projectopenubl.xhandler.representations.idm;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** A domain's storage settings as returned: never the keys, only whether they are set. */
@Schema(name = "StorageSettingsView")
public record StorageSettingsViewRepresentation(String endpoint, String bucket, String region,
        @Schema(description = "Si hay claves de acceso guardadas (nunca se devuelven).") boolean hasCredentials) {}
