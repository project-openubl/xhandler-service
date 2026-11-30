package io.github.projectopenubl.xhandler.representations.idm;

import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** A user of a group, or a user found by the principal lookup. */
@Schema(name = "GroupUserView")
public record GroupUserRepresentation(@Schema(required = true) UUID id, @Schema(required = true) String username, String email) {}
