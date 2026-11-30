package io.github.projectopenubl.xhandler.representations.idm;

import jakarta.validation.constraints.Size;
import java.util.Map;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** Changes some of the domain's name, description and labels (PATCH): what is omitted stays. */
@Schema(name = "PatchDomain")
public record PatchDomainRepresentation(
        @Schema(description = "Nuevo nombre; omitido, no cambia.", pattern = "^[-a-zA-Z0-9_]+$", maxLength = 50) String name,
        @Size(max = 200) String description,
        @Schema(description = "Reemplaza todas las etiquetas; omitidas, no cambian.") Map<String, String> labels,
        @Schema(description = "`default` (el almacenamiento de la instalación) o `s3` (un bucket propio), como storage_class de pulpcore."
                + " Omitido, no cambia.") String storageClass,
        @Schema(description = "El bucket propio con `s3`; sus claves no se devuelven.") @jakarta.validation.Valid StorageSettingsRepresentation storageSettings,
        @Schema(description = "Si las descargas redirigen al bucket propio con un enlace temporal; por omisión no cambia.") Boolean redirectToObjectStorage) {}
