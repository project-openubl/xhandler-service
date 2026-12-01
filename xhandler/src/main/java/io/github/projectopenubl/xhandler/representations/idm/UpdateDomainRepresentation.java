package io.github.projectopenubl.xhandler.representations.idm;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.Map;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** Replaces the domain's name, description and labels (PUT); the old name stops working in paths. */
@Schema(name = "UpdateDomain")
public record UpdateDomainRepresentation(
        @Schema(description = "Nombre del dominio en las rutas de la API: letras, números, guiones y guiones bajos; hasta 50 caracteres;"
                + " no puede ser `api` ni `content`.", pattern = "^[-a-zA-Z0-9_]+$", maxLength = 50)
        @NotBlank String name,
        @Size(max = 200) String description,
        @Schema(description = "Etiquetas libres (clave → valor); omitidas, quedan vacías.") Map<String, String> labels,
        @Schema(description = "`default` (el almacenamiento de la instalación) o `s3` (un bucket propio), como storage_class de pulpcore."
                + " Omitido, no cambia.") String storageClass,
        @Schema(description = "El bucket propio con `s3`; sus claves no se devuelven.") @jakarta.validation.Valid StorageSettingsRepresentation storageSettings,
        @Schema(description = "Si las descargas redirigen al bucket propio con un enlace temporal; por omisión no cambia.") Boolean redirectToObjectStorage) {}
