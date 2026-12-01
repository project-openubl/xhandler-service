package io.github.projectopenubl.xhandler.models;

import io.github.projectopenubl.xhandler.keys.SecretBox;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * A domain's own storage (pulpcore's storage_class/storage_settings, DESIGN.md §6): a {@code
 * current} slot (absent: the installation's storage) and, while a migrate job runs, a {@code
 * target} one. Every method joins the caller's transaction; all but {@link #getRouting} work on the
 * domain the transaction entered.
 */
public interface DomainStorageProvider {

    String CURRENT = "current";
    String TARGET = "target";

    /** One slot: {@code storageClass} is {@code s3} or (a target only) {@code default}; the secret is sealed. */
    record Slot(String slot, String storageClass, Map<String, String> settings, Optional<SecretBox.Sealed> secret) {}

    /** What the file router needs about any domain (SECURITY DEFINER, outside its context). */
    record Routing(Optional<Slot> current, Optional<Slot> target, boolean redirectToObjectStorage, boolean exists) {}

    Routing getRouting(UUID domainId);

    Optional<Slot> getSlot(String slot);

    /** Inserts or replaces a slot of the open domain. */
    void putSlot(UUID domainId, Slot slot);

    void deleteSlot(String slot);

    /** The migration's end: the target becomes current (or, a {@code default} target, the current goes). */
    void promoteTarget();

    /** Slots whose secret a master key other than {@code current} wraps, locked. */
    List<Slot> getSlotsToRewrapForUpdate(String currentMasterKeyId);

    void setSlotSecret(String slot, SecretBox.Sealed sealed);
}
