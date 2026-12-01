package io.github.projectopenubl.xhandler.files;

import java.time.Duration;
import java.util.Optional;

/**
 * Where an {@link S3FileStore} keeps its objects: the installation's ({@link S3Config}) or a
 * domain's own (pulpcore's per-domain storage_settings). Path-style URLs: {@code endpoint/bucket/key}.
 */
public record S3Settings(String endpoint, String bucket, String region, Optional<String> accessKey, Optional<String> secretKey,
        Duration timeout, Duration downloadTtl) {

    public static S3Settings of(S3Config config) {
        return new S3Settings(config.endpoint(), config.bucket(), config.region(), config.accessKey(), config.secretKey(), config.timeout(),
                Duration.ofMinutes(5));
    }

    /** Never the keys: settings appear in logs and errors. */
    @Override
    public String toString() {
        return "S3Settings[endpoint=" + endpoint + ", bucket=" + bucket + ", region=" + region + "]";
    }
}
