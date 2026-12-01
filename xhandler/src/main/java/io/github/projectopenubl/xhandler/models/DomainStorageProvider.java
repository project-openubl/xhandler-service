package io.github.projectopenubl.xhandler.models;

import io.github.projectopenubl.xhandler.keys.SecretBox;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * A domain's storage (pulpcore's storage_class/storage_settings, DESIGN.md §6): absent, the
 * installation's storage (pulp's default domain uses STORAGES). Settings hold what isn't secret;
 * the secret settings are sealed with the SecretBox. Every method joins the caller's transaction;
 * all but {@link #getRouting} work on the domain the transaction entered.
 */
public interface DomainStorageProvider {

    /** A domain's storage: its class ({@code xhandler.storage.FileSystem|S3|Azure}), settings and sealed secrets. */
    record Stored(String storageClass, Map<String, Object> settings, Optional<SecretBox.Sealed> secret) {}

    /** What the file router needs about any domain (SECURITY DEFINER, outside its context). */
    record Routing(Optional<Stored> storage, boolean redirectToObjectStorage, boolean exists) {}

    Routing getRouting(UUID domainId);

    Optional<Stored> get();

    /** Inserts or replaces the open domain's storage. */
    void put(UUID domainId, Stored stored);

    /** The open domain goes back to the installation's storage. */
    void delete();

    /** The open domain's storage when a master key other than {@code current} wraps its secret, locked. */
    Optional<Stored> getToRewrapForUpdate(String currentMasterKeyId);

    void setSecret(SecretBox.Sealed sealed);
}
