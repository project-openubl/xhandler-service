package io.github.projectopenubl.xhandler.representations.idm;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** pulpcore's DomainBackendMigratorSerializer: where to move the domain's files. */
@Schema(name = "MigrateDomainStorage")
public record MigrateDomainStorageRepresentation(
        @Schema(description = "`s3` (un bucket propio) o `default` (el almacenamiento de la instalación).") @NotBlank String storageClass,
        @Schema(description = "Requerido con `s3`.") @Valid StorageSettingsRepresentation storageSettings) {}
