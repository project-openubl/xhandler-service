package io.github.projectopenubl.xhandler.representations.idm;

import java.util.List;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** pulpcore's ObjectRoles: the roles held on one object, and by whom ({@code list_roles}). */
@Schema(name = "ObjectRoles")
public record ObjectRolesRepresentation(@Schema(required = true) List<Entry> roles) {

    @Schema(name = "ObjectRole")
    public record Entry(@Schema(required = true) String role, @Schema(required = true) List<String> users,
            @Schema(required = true) List<String> groups) {}
}
