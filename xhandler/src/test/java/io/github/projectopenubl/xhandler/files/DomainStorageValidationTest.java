package io.github.projectopenubl.xhandler.files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.projectopenubl.xhandler.clients.Egress;
import io.github.projectopenubl.xhandler.managers.DomainStorageManager;
import io.github.projectopenubl.xhandler.representations.idm.StorageSettingsRepresentation;
import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** What a domain owner may give as storage, before any call (the egress rules of production). */
class DomainStorageValidationTest {

    private final DomainStorageManager manager = new DomainStorageManager(null, null, null, new Egress(Optional.empty(), false, false));

    private ApiException refused(String storageClass, StorageSettingsRepresentation settings) {
        return assertThrows(ApiException.class, () -> manager.prepare(UUID.randomUUID(), storageClass, settings));
    }

    @Test
    void only_s3_or_the_installations_storage() {
        assertEquals("storage_settings", refused("filesystem", null).field());
        assertEquals("default", manager.prepare(UUID.randomUUID(), "default", null).storageClass());
        assertEquals("default", manager.prepare(UUID.randomUUID(), null, null).storageClass());
    }

    @Test
    void s3_needs_an_endpoint_a_valid_bucket_and_both_keys_or_none() {
        assertEquals("storage_settings", refused("s3", null).field());
        assertEquals("storage_settings", refused("s3", new StorageSettingsRepresentation("https://s3.example.pe", null, null, null, null)).field());
        assertEquals("storage_settings", refused("s3", new StorageSettingsRepresentation("https://s3.example.pe", "Bad_Bucket", null, null, null)).field());
        assertEquals("storage_settings", refused("s3", new StorageSettingsRepresentation("https://s3.example.pe", "bucket", null, "AK", null)).field());
    }

    @Test
    void the_endpoint_follows_the_egress_rules() {
        // A tenant can't point the platform at itself, the cluster or cloud metadata
        assertEquals("invalid_url", refused("s3", new StorageSettingsRepresentation("http://127.0.0.1:9000", "bucket", null, null, null)).kind());
        assertEquals("invalid_url", refused("s3", new StorageSettingsRepresentation("https://169.254.169.254", "bucket", null, null, null)).kind());
        assertEquals("invalid_url", refused("s3", new StorageSettingsRepresentation("https://10.0.0.5", "bucket", null, null, null)).kind());
    }
}
