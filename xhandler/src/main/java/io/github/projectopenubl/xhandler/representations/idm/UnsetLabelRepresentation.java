package io.github.projectopenubl.xhandler.representations.idm;

import jakarta.validation.constraints.NotNull;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** pulpcore's UnsetLabelSerializer: answers the key and the value it had. */
@Schema(name = "UnsetLabel")
public record UnsetLabelRepresentation(@NotNull String key, @Schema(readOnly = true) String value) {}
