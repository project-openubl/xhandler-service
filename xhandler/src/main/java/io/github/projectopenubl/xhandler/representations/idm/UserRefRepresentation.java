package io.github.projectopenubl.xhandler.representations.idm;

import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

@Schema(name = "UserRef")
public record UserRefRepresentation(@Schema(required = true) UUID id, @Schema(required = true) String username) {}
