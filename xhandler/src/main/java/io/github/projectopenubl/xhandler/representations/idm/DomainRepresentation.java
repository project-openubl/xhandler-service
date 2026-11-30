package io.github.projectopenubl.xhandler.representations.idm;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** A domain, as pulpcore's DomainSerializer: the same in the list and the detail. */
@Schema(name = "Domain")
public record DomainRepresentation(
        UUID id,
        @Schema(description = "Identificador de la plataforma (`xh:domain:<uuid>`), como el PRN de pulpcore.") String prn,
        @Schema(description = "Ruta del dominio en la API (`/api/v1/domains/<nombre>/`), como el pulp_href de pulpcore.") String href,
        String name,
        String description,
        @Schema(description = "Etiquetas libres (clave → valor), como pulp_labels.") Map<String, String> labels,
        @Schema(description = "active, o deleting mientras un trabajo borra sus datos (DELETE /domains/{domain}).") String status,
        Instant createdAt,
        Instant updatedAt,
        @Schema(description = "Permisos del usuario en el dominio (códigos `xhandler.*`).") List<String> permissions) {}
