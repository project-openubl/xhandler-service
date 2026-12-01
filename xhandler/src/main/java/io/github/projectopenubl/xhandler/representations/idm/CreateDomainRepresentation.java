package io.github.projectopenubl.xhandler.representations.idm;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.Map;
import org.eclipse.microprofile.openapi.annotations.enums.SchemaType;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** pulpcore's DomainSerializer on create. */
@Schema(name = "CreateDomain")
public record CreateDomainRepresentation(
        @Schema(description = "Nombre del dominio en las rutas de la API: letras, números, guiones y guiones bajos; hasta 50 caracteres;"
                + " no puede ser `api` ni `content`.", pattern = "^[-a-zA-Z0-9_]+$", maxLength = 50, required = true)
        @NotBlank String name,
        @Size(max = 200) String description,
        @Schema(description = "Etiquetas libres (clave → valor), como pulp_labels.") Map<String, String> xhLabels,
        @Schema(description = "`xhandler.storage.FileSystem`, `xhandler.storage.S3` o `xhandler.storage.Azure`.", required = true)
        @NotBlank String storageClass,
        @Schema(type = SchemaType.OBJECT, description = "Configuración según el backend (pulp's storage_settings).", required = true)
        Map<String, Object> storageSettings,
        @Schema(description = "Si las descargas redirigen al almacenamiento de objetos; por omisión sí.") Boolean redirectToObjectStorage) {}
