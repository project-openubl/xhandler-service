package io.github.projectopenubl.xhandler.representations.idm;

import java.time.Instant;
import java.util.List;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** A role given to a user or group (pulpcore's UserRole/GroupRole serializer). */
@Schema(name = "RoleAssignmentView")
public record RoleAssignmentRepresentation(
        @Schema(required = true) String xhHref,
        @Schema(required = true) String prn,
        @Schema(required = true) Instant xhCreated,
        @Schema(required = true, description = "Nombre del rol.") String role,
        @Schema(description = "El objeto sobre el que vale el rol (href); `null`: global o en un dominio.") String contentObject,
        @Schema(description = "El objeto sobre el que vale el rol (PRN).") String contentObjectPrn,
        @Schema(description = "El dominio donde vale el rol, sobre sus objetos (href); `null`: global o sobre un objeto.") String domain,
        String description,
        @Schema(required = true) List<String> permissions) {}
