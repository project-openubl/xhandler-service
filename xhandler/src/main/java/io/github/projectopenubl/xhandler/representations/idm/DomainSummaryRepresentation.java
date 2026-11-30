package io.github.projectopenubl.xhandler.representations.idm;

import java.util.List;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

@Schema(name = "DomainSummary")
public record DomainSummaryRepresentation(
        UUID id,
        String name,
        String description,
        @Schema(description = "active, o deleting mientras un trabajo borra sus datos (DELETE /domains/{domain}).") String status,
        @Schema(description = "Permisos del usuario en el dominio (códigos `xhandler.*`).") List<String> permissions) {}
