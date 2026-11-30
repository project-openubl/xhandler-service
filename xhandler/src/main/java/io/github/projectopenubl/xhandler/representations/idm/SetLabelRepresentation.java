package io.github.projectopenubl.xhandler.representations.idm;

import jakarta.validation.constraints.NotNull;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** pulpcore's SetLabelSerializer: one label set to a value (empty or null allowed). */
@Schema(name = "SetLabel")
public record SetLabelRepresentation(@NotNull String key, String value) {}
