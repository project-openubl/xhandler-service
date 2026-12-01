package io.github.projectopenubl.xhandler.representations.idm;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** pulpcore's OrphansCleanupSerializer: how old (in minutes) an unreferenced file must be to go. */
@Schema(name = "OrphansCleanup")
public record OrphansCleanupRepresentation(
        @Schema(description = "Minutos que un archivo sin referencias se conserva antes de borrarse; por defecto, la configuración de la instalación.",
                nullable = true) Long orphanProtectionTime) {}
