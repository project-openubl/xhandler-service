package io.github.projectopenubl.xhandler.representations.idm;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.Map;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

@Schema(name = "CreateDomain")
public record CreateDomainRepresentation(
        @Schema(description = "Nombre del dominio en las rutas de la API: letras, números, guiones y guiones bajos; hasta 50 caracteres;"
                + " no puede ser `api` ni `content`.", pattern = "^[-a-zA-Z0-9_]+$", maxLength = 50)
        @NotBlank String name,
        @Size(max = 200) String description,
        @Schema(description = "Etiquetas libres (clave → valor), como pulp_labels.") Map<String, String> labels,
        @Schema(description = "`default` (el almacenamiento de la instalación) o `s3` (un bucket propio), como storage_class de pulpcore.")
        String storageClass,
        @Schema(description = "El bucket propio con `s3`; sus claves no se devuelven.") @jakarta.validation.Valid StorageSettingsRepresentation storageSettings,
        @Schema(description = "Si las descargas redirigen al bucket propio con un enlace temporal; por omisión sí.") Boolean redirectToObjectStorage) {}
