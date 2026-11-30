package io.github.projectopenubl.xhandler.representations.idm;

import jakarta.validation.constraints.NotBlank;
import java.util.List;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** pulpcore's add_role/remove_role body: a role and the users and groups that gain or lose it on the domain. */
@Schema(name = "DomainRoleRequest")
public record DomainRoleRequestRepresentation(
        @Schema(required = true) @NotBlank String role,
        @Schema(description = "Nombres de usuario.") List<String> users,
        @Schema(description = "Nombres de grupo.") List<String> groups) {}
