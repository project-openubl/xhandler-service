package io.github.projectopenubl.xhandler.representations.idm;

import jakarta.validation.constraints.Size;
import java.util.Map;
import org.eclipse.microprofile.openapi.annotations.enums.SchemaType;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** pulpcore's DomainSerializer on PATCH: what is omitted stays; settings merge when the class is unchanged. */
@Schema(name = "PatchDomain")
public record PatchDomainRepresentation(
        @Schema(pattern = "^[-a-zA-Z0-9_]+$", maxLength = 50) String name,
        @Size(max = 200) String description,
        Map<String, String> xhLabels,
        String storageClass,
        @Schema(type = SchemaType.OBJECT) Map<String, Object> storageSettings,
        Boolean redirectToObjectStorage) {}
