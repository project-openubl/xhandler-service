package io.github.projectopenubl.xhandler.representations.idm;

import java.util.List;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

@Schema(name = "Domain")
public record DomainRepresentation(
        UUID id,
        String name,
        String description,
        String status,
        int retentionYears,
        @Schema(description = "Permisos del usuario en el dominio (códigos `xhandler.*`).") List<String> permissions) {}
