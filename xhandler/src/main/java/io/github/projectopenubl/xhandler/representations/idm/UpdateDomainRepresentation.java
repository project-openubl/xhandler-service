package io.github.projectopenubl.xhandler.representations.idm;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.Map;
import org.eclipse.microprofile.openapi.annotations.enums.SchemaType;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** pulpcore's DomainSerializer on PUT: the whole domain; settings merge over the stored ones when the class is unchanged. */
@Schema(name = "UpdateDomain")
public record UpdateDomainRepresentation(
        @Schema(pattern = "^[-a-zA-Z0-9_]+$", maxLength = 50, required = true) @NotBlank String name,
        @Size(max = 200) String description,
        @Schema(description = "Etiquetas libres; omitidas, quedan vacías.") Map<String, String> xhLabels,
        @Schema(required = true) @NotBlank String storageClass,
        @Schema(type = SchemaType.OBJECT, required = true) Map<String, Object> storageSettings,
        Boolean redirectToObjectStorage) {}
