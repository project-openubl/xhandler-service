package io.github.projectopenubl.xhandler.managers;

import io.github.projectopenubl.xhandler.clients.Egress;
import io.github.projectopenubl.xhandler.files.DomainStores;
import io.github.projectopenubl.xhandler.files.FileStore;
import io.github.projectopenubl.xhandler.files.S3FileStore;
import io.github.projectopenubl.xhandler.files.S3Settings;
import io.github.projectopenubl.xhandler.keys.SecretBox;
import io.github.projectopenubl.xhandler.models.DomainStorageProvider;
import io.github.projectopenubl.xhandler.representations.idm.StorageSettingsRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.StorageSettingsViewRepresentation;
import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import jakarta.enterprise.context.ApplicationScoped;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A domain's storage as pulpcore's storage_class/storage_settings (DESIGN.md §6): validates what a
 * domain owner sends (S3 only; the endpoint is tenant input, so the egress rules apply and the
 * bucket must answer, as pulp's _validate_storage_backend), seals the keys, and stores slots. A
 * domain owner can't pick a directory on the server: no filesystem storage per domain.
 */
@ApplicationScoped
public class DomainStorageManager {

    /** The installation's storage, as a value of storage_class (pulp's default domain's STORAGES). */
    public static final String DEFAULT = "default";
    public static final String S3 = "s3";

    private static final JsonMapper JSON = JsonMapper.builderWithJackson2Defaults().build();

    /** A validated storage, its secret sealed: safe in a job's args or a slot. */
    public record Spec(String storageClass, Map<String, String> settings, Optional<SecretBox.Sealed> secret) {

        public Map<String, Object> toArgs() {
            Map<String, Object> args = new LinkedHashMap<>();
            args.put("storage_class", storageClass);
            args.put("settings", settings);
            secret.ifPresent(s -> {
                args.put("ciphertext", Base64.getEncoder().encodeToString(s.ciphertext()));
                args.put("wrapped_data_key", Base64.getEncoder().encodeToString(s.wrappedDataKey()));
                args.put("master_key_id", s.masterKeyId());
            });
            return args;
        }

        public static Spec fromArgs(JsonNode args) {
            Map<String, String> settings = new LinkedHashMap<>();
            args.get("settings").properties().forEach(e -> settings.put(e.getKey(), e.getValue().asString()));
            Optional<SecretBox.Sealed> secret = args.has("ciphertext")
                    ? Optional.of(new SecretBox.Sealed(Base64.getDecoder().decode(args.get("ciphertext").asString()),
                            Base64.getDecoder().decode(args.get("wrapped_data_key").asString()), args.get("master_key_id").asString()))
                    : Optional.empty();
            return new Spec(args.get("storage_class").asString(), settings, secret);
        }
    }

    private final DomainStores stores;
    private final DomainStorageProvider storage;
    private final SecretBox box;
    private final Egress egress;

    public DomainStorageManager(DomainStores stores, DomainStorageProvider storage, SecretBox box, Egress egress) {
        this.stores = stores;
        this.storage = storage;
        this.box = box;
        this.egress = egress;
    }

    /**
     * Validates a storage for {@code domainId} and seals its keys: {@code default} (the
     * installation's) or {@code s3} with an endpoint the platform may call and a bucket that answers.
     */
    public Spec prepare(UUID domainId, String storageClass, StorageSettingsRepresentation settings) {
        if (storageClass == null || DEFAULT.equals(storageClass)) {
            return new Spec(DEFAULT, Map.of(), Optional.empty());
        }
        if (!S3.equals(storageClass)) {
            throw invalid("El almacenamiento debe ser `s3` (un bucket propio) o `default` (el de la instalación).");
        }
        if (settings == null || blank(settings.endpoint()) || blank(settings.bucket())) {
            throw invalid("Indique la URL del servicio S3 y el bucket.");
        }
        if ((blank(settings.accessKey())) != (blank(settings.secretKey()))) {
            throw invalid("Indique la clave de acceso y la clave secreta, o ninguna.");
        }
        if (!settings.bucket().matches("[a-z0-9][a-z0-9.-]{1,61}[a-z0-9]")) {
            throw invalid("El nombre del bucket no es válido.");
        }
        // Tenant input: the egress rules (https, public addresses, the proxy) before any call
        egress.check(settings.endpoint());
        String region = blank(settings.region()) ? "us-east-1" : settings.region().strip();
        S3Settings s3 = new S3Settings(settings.endpoint().strip(), settings.bucket().strip(), region,
                Optional.ofNullable(blank(settings.accessKey()) ? null : settings.accessKey()),
                Optional.ofNullable(blank(settings.secretKey()) ? null : settings.secretKey()), Duration.ofSeconds(10));
        S3FileStore store = stores.tenantStore(s3);
        try {
            store.check(FileStore.keyOf(domainId, ""));
        } catch (S3FileStore.StorageException e) {
            throw invalid("No se pudo usar el bucket con esos datos: " + e.getMessage() + ".");
        }
        Map<String, String> plain = new LinkedHashMap<>();
        plain.put("endpoint", s3.endpoint());
        plain.put("bucket", s3.bucket());
        plain.put("region", s3.region());
        Optional<SecretBox.Sealed> secret = Optional.empty();
        if (s3.accessKey().isPresent()) {
            Map<String, String> keys = Map.of("access_key", s3.accessKey().get(), "secret_key", s3.secretKey().get());
            secret = Optional.of(box.seal(JSON.writeValueAsString(keys).getBytes(StandardCharsets.UTF_8), DomainStores.secretContext(domainId)));
        }
        return new Spec(S3, plain, secret);
    }

    /** Sets the open domain's current storage (pulp's update: the settings, not the files). Joins the caller's transaction. */
    public void applyCurrent(UUID domainId, Spec spec) {
        if (DEFAULT.equals(spec.storageClass())) {
            storage.deleteSlot(DomainStorageProvider.CURRENT);
        } else {
            storage.putSlot(domainId, new DomainStorageProvider.Slot(DomainStorageProvider.CURRENT, spec.storageClass(), spec.settings(), spec.secret()));
        }
    }

    /** Starts a migration of the open domain: the target slot. Joins the caller's transaction. */
    public void setTarget(UUID domainId, Spec spec) {
        storage.putSlot(domainId, new DomainStorageProvider.Slot(DomainStorageProvider.TARGET, spec.storageClass(), spec.settings(), spec.secret()));
    }

    /** Whether the open domain is migrating its files. Joins the caller's transaction. */
    public boolean isMigrating() {
        return storage.getSlot(DomainStorageProvider.TARGET).isPresent();
    }

    /** What a domain's representation shows about its storage, read for any domain (no secrets). */
    public View view(UUID domainId) {
        return view(storage.getRouting(domainId));
    }

    /** {@code storageClass} {@code default} or {@code s3}; {@code settings} null for the installation's. */
    public record View(String storageClass, StorageSettingsViewRepresentation settings, boolean redirectToObjectStorage, boolean migrating) {}

    static View view(DomainStorageProvider.Routing routing) {
        return routing.current()
                .map(slot -> new View(S3, new StorageSettingsViewRepresentation(slot.settings().get("endpoint"), slot.settings().get("bucket"),
                        slot.settings().get("region"), slot.secret().isPresent()), routing.redirectToObjectStorage(), routing.target().isPresent()))
                .orElse(new View(DEFAULT, null, routing.redirectToObjectStorage(), routing.target().isPresent()));
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private static ApiException invalid(String message) {
        // pulpcore puts backend errors under storage_settings
        return ApiException.field("storage_settings", message);
    }
}
