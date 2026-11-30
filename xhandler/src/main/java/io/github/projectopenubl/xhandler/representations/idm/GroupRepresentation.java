package io.github.projectopenubl.xhandler.representations.idm;

import java.time.Instant;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

@Schema(name = "GroupView")
public record GroupRepresentation(
        @Schema(required = true) UUID id, @Schema(required = true) String name, @Schema(required = true) Instant createdAt) {}
