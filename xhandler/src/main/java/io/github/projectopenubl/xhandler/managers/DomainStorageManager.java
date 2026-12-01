package io.github.projectopenubl.xhandler.managers;

import io.github.projectopenubl.xhandler.clients.Egress;
import io.github.projectopenubl.xhandler.files.AzureFileStore;
import io.github.projectopenubl.xhandler.files.DomainStores;
import io.github.projectopenubl.xhandler.files.FileStore;
import io.github.projectopenubl.xhandler.files.FilesystemFileStore;
import io.github.projectopenubl.xhandler.files.S3FileStore;
import io.github.projectopenubl.xhandler.files.StorageBackends;
import io.github.projectopenubl.xhandler.keys.SecretBox;
import io.github.projectopenubl.xhandler.models.DomainStorageProvider;
import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import jakarta.enterprise.context.ApplicationScoped;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A domain's storage as pulpcore's storage_class/storage_settings (serializers/domain.py,
 * DESIGN.md §6): validates the settings with pulp's rules per backend ({@link StorageBackends}),
 * merges them over the current ones on update when the class is unchanged, proves them by building
 * the backend (pulp's _validate_storage_backend), seals the write-only ones, and shows them with
 * {@code hidden_fields}. Remote endpoints (S3, Azure) pass the egress rules first: this app's
 * network policy, not a difference from pulp.
 */
@ApplicationScoped
public class DomainStorageManager {

    private static final org.jboss.logging.Logger LOG = org.jboss.logging.Logger.getLogger(DomainStorageManager.class);

    private static final JsonMapper JSON = JsonMapper.builderWithJackson2Defaults().build();

    /** A validated storage: its class, its settings (with defaults) and its secrets in clear (memory only). */
    public record Spec(String storageClass, Map<String, Object> settings, Map<String, String> secrets) {
        /** Never the secrets: specs appear in logs. */
        @Override
        public String toString() {
            return "Spec[" + storageClass + ", " + settings + "]";
        }
    }

    /** What a domain's representation shows about its storage (pulp's DomainSerializer fields). */
    public record View(String storageClass, Map<String, Object> settings, boolean redirectToObjectStorage) {}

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
     * Validates a storage for {@code domainId} as pulp's DomainSerializer: {@code storageClass} one of
     * pulp's backends (null keeps the current class on update), the settings per backend merged over
     * {@code current} when the class is unchanged, and the backend built and tried.
     */
    public Spec prepare(UUID domainId, String storageClass, Map<String, Object> incoming, Optional<Spec> current) {
        String chosen = storageClass != null ? storageClass : current.map(Spec::storageClass).orElse(null);
        if (chosen == null || chosen.isBlank()) {
            throw ApiException.field("storage_class", "Este campo es obligatorio.");
        }
        if (!StorageBackends.CLASSES.contains(chosen)) {
            throw ApiException.field("storage_class", "\"" + chosen + "\" no es una opción válida.");
        }
        // pulp's StorageSettingsSerializer: the same class merges over what is stored; another class replaces it
        Map<String, Object> merged = new LinkedHashMap<>();
        if (current.isPresent() && current.get().storageClass().equals(chosen)) {
            merged.putAll(current.get().settings());
            merged.putAll(current.get().secrets());
        }
        List<StorageBackends.Field> fields = StorageBackends.fields(chosen);
        if (incoming != null) {
            for (Map.Entry<String, Object> e : incoming.entrySet()) {
                String key = e.getKey().toLowerCase(java.util.Locale.ROOT);
                if (fields.stream().noneMatch(f -> f.name().equals(key))) {
                    throw ApiException.field("storage_settings", key + ": Campo inesperado.");
                }
                merged.put(key, e.getValue());
            }
        }
        Map<String, Object> settings = new LinkedHashMap<>();
        Map<String, String> secrets = new LinkedHashMap<>();
        for (StorageBackends.Field field : fields) {
            Object value = coerce(field, merged.containsKey(field.name()) ? merged.get(field.name()) : field.defaultValue());
            if (value == null && field.required()) {
                throw ApiException.field("storage_settings", field.name() + ": Este campo es obligatorio.");
            }
            if (value instanceof String text && text.isBlank() && !field.allowBlank() && field.required()) {
                throw ApiException.field("storage_settings", field.name() + ": Este campo no puede estar vacío.");
            }
            if (field.writeOnly()) {
                if (value != null) {
                    secrets.put(field.name(), value.toString());
                }
            } else {
                settings.put(field.name(), value);
            }
        }
        if (StorageBackends.S3.equals(chosen) && secrets.get("secret_key") == null) {
            // pulp's AmazonS3SettingsSerializer.validate: a secret_key (or a security token, not supported here)
            throw ApiException.field("storage_settings", "secret_key: Indique la clave secreta.");
        }
        Spec spec = new Spec(chosen, settings, secrets);
        tryBackend(domainId, spec);
        return spec;
    }

    /** pulp's _validate_storage_backend: builds the backend with the settings and uses it once. */
    private void tryBackend(UUID domainId, Spec spec) {
        try {
            switch (spec.storageClass()) {
                case StorageBackends.FILE_SYSTEM -> ((FilesystemFileStore) stores.build(spec.storageClass(), spec.settings(), spec.secrets())).check();
                case StorageBackends.S3 -> {
                    Object endpoint = spec.settings().get("endpoint_url");
                    if (endpoint != null) {
                        egress.check(endpoint.toString());
                    }
                    ((S3FileStore) stores.build(spec.storageClass(), spec.settings(), spec.secrets())).check(FileStore.keyOf(domainId, ""));
                }
                case StorageBackends.AZURE -> {
                    AzureFileStore store = (AzureFileStore) stores.build(spec.storageClass(), spec.settings(), spec.secrets());
                    egress.check(AzureFileStore.endpoint(spec.secrets().get("account_name"), !Boolean.FALSE.equals(spec.settings().get("azure_ssl")),
                            String.valueOf(spec.settings().get("endpoint_suffix")), spec.secrets().get("connection_string")));
                    store.check();
                }
                default -> throw new IllegalStateException(spec.storageClass());
            }
        } catch (ApiException e) {
            throw e;
        } catch (RuntimeException e) {
            // The SDK's message can name hosts and internals: logged, not returned (AGENTS.md)
            LOG.infof("domain %s storage refused: %s", domainId, e.getMessage());
            throw ApiException.field("storage_settings",
                    "La configuración del almacenamiento tiene valores incorrectos, o el almacenamiento no respondió.");
        }
    }

    private static Object coerce(StorageBackends.Field field, Object value) {
        if (value == null) {
            return null;
        }
        try {
            return switch (field.type()) {
                case STRING -> value.toString();
                case INTEGER -> value instanceof Number n ? n.intValue() : Integer.valueOf(value.toString().strip());
                case BOOLEAN -> value instanceof Boolean b ? b : switch (value.toString().strip().toLowerCase(java.util.Locale.ROOT)) {
                    case "true", "1" -> true;
                    case "false", "0" -> false;
                    default -> throw new IllegalArgumentException();
                };
            };
        } catch (IllegalArgumentException e) {
            throw ApiException.field("storage_settings", field.name() + ": Valor no válido.");
        }
    }

    /** The domain's storage with its secrets, or empty for the installation's (read for any domain). */
    public Optional<Spec> current(UUID domainId) {
        DomainStorageProvider.Routing routing = storage.getRouting(domainId);
        return routing.storage().map(s -> new Spec(s.storageClass(), withoutMarker(s.settings()), stores.secrets(domainId, s)));
    }

    /**
     * The names of the write-only fields that hold a value, kept beside the settings when they're
     * saved, so showing {@code hidden_fields} never decrypts the secrets.
     */
    static final String SECRETS_SET = "_secrets_set";

    private static Map<String, Object> withoutMarker(Map<String, Object> settings) {
        if (!settings.containsKey(SECRETS_SET)) {
            return settings;
        }
        Map<String, Object> copy = new LinkedHashMap<>(settings);
        copy.remove(SECRETS_SET);
        return copy;
    }

    /** Sets the open domain's storage (pulp's update: the settings, not the files). Joins the caller's transaction. */
    public void apply(UUID domainId, Spec spec) {
        Map<String, Object> settings = new LinkedHashMap<>(withoutMarker(spec.settings()));
        settings.put(SECRETS_SET, spec.secrets().entrySet().stream().filter(e -> e.getValue() != null && !e.getValue().isEmpty())
                .map(Map.Entry::getKey).sorted().toList());
        storage.put(domainId, new DomainStorageProvider.Stored(spec.storageClass(), settings, seal(domainId, spec.secrets())));
        stores.invalidate(domainId);
    }

    private Optional<SecretBox.Sealed> seal(UUID domainId, Map<String, String> secrets) {
        return secrets.isEmpty() ? Optional.empty()
                : Optional.of(box.seal(JSON.writeValueAsString(secrets).getBytes(StandardCharsets.UTF_8), DomainStores.secretContext(domainId)));
    }

    /** A spec as a task's args: the secrets sealed (never readable through the tasks API). */
    public Map<String, Object> toArgs(UUID domainId, Spec spec) {
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("storage_class", spec.storageClass());
        args.put("settings", spec.settings());
        seal(domainId, spec.secrets()).ifPresent(s -> {
            args.put("ciphertext", Base64.getEncoder().encodeToString(s.ciphertext()));
            args.put("wrapped_data_key", Base64.getEncoder().encodeToString(s.wrappedDataKey()));
            args.put("master_key_id", s.masterKeyId());
        });
        return args;
    }

    public Spec fromArgs(UUID domainId, JsonNode args) {
        Map<String, Object> settings = JSON.convertValue(args.get("settings"), new tools.jackson.core.type.TypeReference<LinkedHashMap<String, Object>>() {});
        Optional<SecretBox.Sealed> sealed = args.has("ciphertext")
                ? Optional.of(new SecretBox.Sealed(Base64.getDecoder().decode(args.get("ciphertext").asString()),
                        Base64.getDecoder().decode(args.get("wrapped_data_key").asString()), args.get("master_key_id").asString()))
                : Optional.empty();
        DomainStorageProvider.Stored stored = new DomainStorageProvider.Stored(args.get("storage_class").asString(), settings, sealed);
        return new Spec(stored.storageClass(), settings, stores.secrets(domainId, stored));
    }

    /** What a domain shows about its storage, read for any domain: pulp's output with {@code hidden_fields}. */
    public View view(UUID domainId) {
        DomainStorageProvider.Routing routing = storage.getRouting(domainId);
        if (routing.storage().isEmpty()) {
            // The installation's storage, as pulp shows the default domain's (from settings)
            DomainStores.InstallationStorage installation = stores.installationStorage();
            Map<String, Object> shown = new LinkedHashMap<>();
            Map<String, Boolean> set = new LinkedHashMap<>();
            for (StorageBackends.Field field : StorageBackends.fields(installation.storageClass())) {
                if (field.writeOnly()) {
                    set.put(field.name(), installation.secretsSet().getOrDefault(field.name(), false));
                } else {
                    shown.put(field.name(), installation.settings().containsKey(field.name()) ? installation.settings().get(field.name()) : field.defaultValue());
                }
            }
            shown.put("hidden_fields", hiddenFields(set));
            return new View(installation.storageClass(), shown, routing.redirectToObjectStorage());
        }
        DomainStorageProvider.Stored stored = routing.storage().get();
        // Which secrets are set, from the marker saved beside them; older rows decrypt once
        java.util.Set<String> present = stored.settings().get(SECRETS_SET) instanceof List<?> names
                ? names.stream().map(String::valueOf).collect(java.util.stream.Collectors.toSet())
                : stores.secrets(domainId, stored).entrySet().stream().filter(e -> e.getValue() != null && !e.getValue().isEmpty())
                        .map(Map.Entry::getKey).collect(java.util.stream.Collectors.toSet());
        Map<String, Object> shown = new LinkedHashMap<>();
        Map<String, Boolean> set = new LinkedHashMap<>();
        for (StorageBackends.Field field : StorageBackends.fields(stored.storageClass())) {
            if (field.writeOnly()) {
                set.put(field.name(), present.contains(field.name()));
            } else {
                shown.put(field.name(), stored.settings().containsKey(field.name()) ? stored.settings().get(field.name()) : field.defaultValue());
            }
        }
        shown.put("hidden_fields", hiddenFields(set));
        return new View(stored.storageClass(), shown, routing.redirectToObjectStorage());
    }

    /** pulp's HiddenFieldsMixin: each write-only field and whether it is set. */
    private static List<Map<String, Object>> hiddenFields(Map<String, Boolean> set) {
        List<Map<String, Object>> hidden = new ArrayList<>();
        set.forEach((name, isSet) -> {
            Map<String, Object> field = new LinkedHashMap<>();
            field.put("name", name);
            field.put("is_set", isSet);
            hidden.add(field);
        });
        return hidden;
    }
}
