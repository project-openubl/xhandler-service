package io.github.projectopenubl.xhandler.files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.projectopenubl.xhandler.clients.Egress;
import io.github.projectopenubl.xhandler.managers.DomainStorageManager;
import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** pulp's storage validation that happens before any backend is built: classes, required and unknown settings, the egress rules. */
class DomainStorageValidationTest {

    private final DomainStorageManager manager = new DomainStorageManager(null, null, null, new Egress(Optional.empty(), false, false));

    private ApiException refused(String storageClass, Map<String, Object> settings) {
        return assertThrows(ApiException.class, () -> manager.prepare(UUID.randomUUID(), storageClass, settings, Optional.empty()));
    }

    private static Map<String, Object> s3(String endpoint) {
        Map<String, Object> settings = new java.util.LinkedHashMap<>();
        settings.put("access_key", "AK");
        settings.put("secret_key", "SK");
        settings.put("bucket_name", "bucket");
        settings.put("endpoint_url", endpoint);
        return settings;
    }

    @Test
    void the_class_is_one_of_pulps_backends() {
        assertEquals("storage_class", refused(null, Map.of()).field());
        assertEquals("storage_class", refused("s3", Map.of()).field());
        assertEquals("storage_class", refused("xhandler.storage.Google", Map.of()).field());
    }

    @Test
    void settings_follow_the_backends_fields() {
        assertEquals("storage_settings", refused("xhandler.storage.S3", Map.of("bucket_name", "b")).field());
        assertEquals("storage_settings", refused("xhandler.storage.S3", Map.of("access_key", "AK", "bucket_name", "b")).field());
        assertEquals("storage_settings", refused("xhandler.storage.FileSystem", Map.of()).field());
        assertEquals("storage_settings", refused("xhandler.storage.Azure", Map.of("azure_container", "c")).field());
        Map<String, Object> unexpected = s3("https://s3.example.pe");
        unexpected.put("gzip", true);
        assertEquals("storage_settings", refused("xhandler.storage.S3", unexpected).field());
        Map<String, Object> wrongType = s3("https://s3.example.pe");
        wrongType.put("querystring_expire", "pronto");
        assertEquals("storage_settings", refused("xhandler.storage.S3", wrongType).field());
    }

    @Test
    void a_remote_endpoint_follows_the_egress_rules() {
        // A tenant can't point the platform at itself, the cluster or cloud metadata
        assertEquals("invalid_url", refused("xhandler.storage.S3", s3("http://127.0.0.1:9000")).kind());
        assertEquals("invalid_url", refused("xhandler.storage.S3", s3("https://169.254.169.254")).kind());
        assertEquals("invalid_url", refused("xhandler.storage.S3", s3("https://10.0.0.5")).kind());
    }
}
