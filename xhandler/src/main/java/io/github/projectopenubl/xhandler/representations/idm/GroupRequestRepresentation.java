package io.github.projectopenubl.xhandler.representations.idm;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

@Schema(name = "GroupRequest")
public record GroupRequestRepresentation(@Schema(required = true, maxLength = 150) @NotBlank @Size(max = 150) String name) {}
