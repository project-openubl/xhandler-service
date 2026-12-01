package io.github.projectopenubl.xhandler.representations.idm;

import jakarta.validation.constraints.NotBlank;
import java.util.Map;
import org.eclipse.microprofile.openapi.annotations.enums.SchemaType;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** pulpcore's DomainBackendMigratorSerializer: where to move the request domain's files. */
@Schema(name = "MigrateDomainStorage")
public record MigrateDomainStorageRepresentation(
        @Schema(required = true) @NotBlank String storageClass,
        @Schema(type = SchemaType.OBJECT, required = true) Map<String, Object> storageSettings) {}
