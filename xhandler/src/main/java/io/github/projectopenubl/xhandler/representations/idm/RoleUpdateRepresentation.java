package io.github.projectopenubl.xhandler.representations.idm;

import jakarta.validation.constraints.Size;
import java.util.List;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** A partial change of a role: absent fields stay as they are. */
@Schema(name = "RoleUpdate")
public record RoleUpdateRepresentation(
        @Size(min = 1, max = 128) String name, @Size(max = 500) String description, List<String> permissions) {}
