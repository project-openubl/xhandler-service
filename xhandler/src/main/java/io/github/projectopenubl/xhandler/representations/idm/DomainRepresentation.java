package io.github.projectopenubl.xhandler.representations.idm;

import java.time.Instant;
import java.util.Map;
import org.eclipse.microprofile.openapi.annotations.enums.SchemaType;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** A domain, as pulpcore's DomainSerializer (the same in the list and the detail). */
@Schema(name = "Domain")
public record DomainRepresentation(
        @Schema(description = "Ruta del dominio en la API (`/xhandler/default/api/v1/domains/<id>/`), como el pulp_href de pulpcore.")
        String xhHref,
        @Schema(description = "PRN del dominio (`prn:xhandler.domain:<uuid>`), como el de pulpcore.") String prn,
        @Schema(description = "Cuándo se creó, como pulp_created.") Instant xhCreated,
        @Schema(description = "Cuándo cambió por última vez, como pulp_last_updated.") Instant xhLastUpdated,
        @Schema(description = "Nombre único del dominio: va en las rutas de la API.") String name,
        String description,
        @Schema(description = "Etiquetas libres (clave → valor), como pulp_labels.") Map<String, String> xhLabels,
        @Schema(description = "Backend del almacenamiento: `xhandler.storage.FileSystem`, `xhandler.storage.S3` o `xhandler.storage.Azure`,"
                + " como storage_class de pulpcore.") String storageClass,
        @Schema(type = SchemaType.OBJECT, description = "Configuración del almacenamiento según el backend, como storage_settings de pulpcore:"
                + " los campos secretos no se devuelven; `hidden_fields` dice cuáles están puestos.") Map<String, Object> storageSettings,
        @Schema(description = "Si las descargas redirigen al almacenamiento de objetos propio con un enlace temporal, como el de pulpcore.")
        boolean redirectToObjectStorage) {}
