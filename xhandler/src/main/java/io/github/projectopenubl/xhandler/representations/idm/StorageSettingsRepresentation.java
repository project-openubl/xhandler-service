package io.github.projectopenubl.xhandler.representations.idm;

import jakarta.validation.constraints.Size;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * A domain's own S3 bucket, as pulpcore's AmazonS3SettingsSerializer. The keys are write-only:
 * never returned (see {@link StorageSettingsViewRepresentation}).
 */
@Schema(name = "StorageSettings", description = "Un bucket S3 propio del dominio (con `s3`); sus claves no se devuelven.")
public record StorageSettingsRepresentation(
        @Schema(description = "URL del servicio S3 (https, dirección pública), p. ej. `https://s3.us-east-1.amazonaws.com`.") @Size(max = 500) String endpoint,
        @Schema(description = "Bucket donde se guardan los archivos del dominio.") @Size(max = 255) String bucket,
        @Schema(description = "Región; por omisión `us-east-1`.") @Size(max = 100) String region,
        @Schema(description = "Clave de acceso; solo escritura.", writeOnly = true) @Size(max = 500) String accessKey,
        @Schema(description = "Clave secreta; solo escritura.", writeOnly = true) @Size(max = 500) String secretKey) {

    /** Never the keys. */
    @Override
    public String toString() {
        return "StorageSettings[endpoint=" + endpoint + ", bucket=" + bucket + ", region=" + region + "]";
    }
}
