package io.github.projectopenubl.xhandler.representations.idm;

import java.util.List;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** pulpcore's NestedRole: a role given to (or taken from) users and groups on one object. */
@Schema(name = "NestedRole")
public record NestedRoleRepresentation(
        @Schema(required = true) String role,
        List<String> users,
        List<String> groups) {

    public List<String> usersOrEmpty() {
        return users == null ? List.of() : users;
    }

    public List<String> groupsOrEmpty() {
        return groups == null ? List.of() : groups;
    }
}
