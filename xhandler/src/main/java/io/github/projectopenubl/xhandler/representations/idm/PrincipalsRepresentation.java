package io.github.projectopenubl.xhandler.representations.idm;

import java.util.List;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** Users and groups matching a lookup exactly (no browsing of the platform's users). */
@Schema(name = "PrincipalsView")
public record PrincipalsRepresentation(
        @Schema(required = true) List<GroupUserRepresentation> users, @Schema(required = true) List<GroupRefRepresentation> groups) {}
