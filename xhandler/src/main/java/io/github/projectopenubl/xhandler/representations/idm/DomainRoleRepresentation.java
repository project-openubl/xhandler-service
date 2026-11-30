package io.github.projectopenubl.xhandler.representations.idm;

import java.util.List;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** A role assigned on a domain, with the users and groups that have it there (pulpcore's list_roles). */
@Schema(name = "DomainRoleView")
public record DomainRoleRepresentation(
        @Schema(required = true) String role,
        String description,
        @Schema(required = true) List<UserRefRepresentation> users,
        @Schema(required = true) List<GroupRefRepresentation> groups) {}
