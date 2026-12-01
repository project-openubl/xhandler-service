package io.github.projectopenubl.xhandler.representations.idm;

import java.time.Instant;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

@Schema(name = "GroupView")
public record GroupRepresentation(
        @Schema(required = true) String xhHref,
        @Schema(required = true) String prn,
        @Schema(required = true) UUID id,
        @Schema(required = true) String name,
        @Schema(required = true) Instant xhCreated,
        @Schema(description = "Usuarios del grupo. Solo al responder un grupo (detalle, alta, renombre); null en listas.") Long userCount,
        @Schema(description = "Asignaciones de roles del grupo, en cualquier alcance. Solo al responder un grupo; null en listas.")
                Long roleCount) {}
