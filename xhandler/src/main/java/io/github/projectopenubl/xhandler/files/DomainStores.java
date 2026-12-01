package io.github.projectopenubl.xhandler.files;

import io.github.projectopenubl.xhandler.clients.Egress;
import io.github.projectopenubl.xhandler.keys.SecretBox;
import io.github.projectopenubl.xhandler.models.DomainStorageProvider;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.runtime.LaunchMode;
import jakarta.enterprise.context.ApplicationScoped;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * The stores files live in (DESIGN.md §6, §13): the installation's (S3 or, in development, a
 * directory: pulp's default domain on STORAGES) and each domain's own (pulpcore's per-domain
 * storage: FileSystem, S3 or Azure). A domain's store is built from its settings (secrets opened
 * with the SecretBox) and cached for {@code xhandler.storage.domain-cache-ttl}, like pulp's
 * {@code storages} cache: another pod's change shows here within that time; this pod's own changes
 * drop the entry at once ({@link #invalidate}). Remote stores are reached through the egress client
 * (DESIGN.md §16).
 */
@ApplicationScoped
public class DomainStores {

    private static final JsonMapper JSON = JsonMapper.builderWithJackson2Defaults().build();

    /** How a domain's files are stored now: {@code store} null is the installation's. */
    public record Route(FileStore store, boolean redirectToObjectStorage) {}

    private record Cached(Route route, long expiresAt) {}

    private final FileStore installation;
    private final String kind;
    private final String dir;
    private final S3Config s3;
    private final DomainStorageProvider storage;
    private final SecretBox box;
    private final Egress egress;
    private final Duration ttl;
    private final Map<UUID, Cached> cache = new ConcurrentHashMap<>();

    public DomainStores(
            @ConfigProperty(name = "xhandler.storage.kind", defaultValue = "s3") String kind,
            @ConfigProperty(name = "xhandler.storage.dir", defaultValue = "target/files") String dir,
            @ConfigProperty(name = "xhandler.storage.domain-cache-ttl", defaultValue = "5s") Duration ttl,
            S3Config s3,
            DomainStorageProvider storage,
            SecretBox box,
            Egress egress) {
        this.installation = switch (kind) {
            case "filesystem" -> {
                if (LaunchMode.current() == LaunchMode.NORMAL && !s3.allowFilesystemInProduction()) {
                    throw new IllegalStateException("xhandler.storage.kind=filesystem is for development and tests only");
                }
                yield new FilesystemFileStore(Path.of(dir));
            }
            case "s3" -> new S3FileStore(s3);
            default -> throw new IllegalStateException("unknown xhandler.storage.kind: " + kind);
        };
        this.kind = kind;
        this.dir = dir;
        this.s3 = s3;
        this.storage = storage;
        this.box = box;
        this.egress = egress;
        this.ttl = ttl;
    }

    /** The installation's store: the default domain, domains without their own storage, platform files, /status health. */
    public FileStore installation() {
        return installation;
    }

    /** The installation's storage as pulp shows the default domain's: its class and settings (no secrets). */
    public InstallationStorage installationStorage() {
        if ("filesystem".equals(kind)) {
            return new InstallationStorage(StorageBackends.FILE_SYSTEM, Map.of("location", Path.of(dir).toAbsolutePath().toString()), Map.of());
        }
        Map<String, Object> settings = new java.util.LinkedHashMap<>();
        settings.put("bucket_name", s3.bucket());
        settings.put("region_name", s3.region());
        settings.put("endpoint_url", s3.endpoint());
        return new InstallationStorage(StorageBackends.S3, settings,
                Map.of("access_key", s3.accessKey().isPresent(), "secret_key", s3.secretKey().isPresent()));
    }

    /** The installation's storage class, settings and which secrets it has. */
    public record InstallationStorage(String storageClass, Map<String, Object> settings, Map<String, Boolean> secretsSet) {}

    /** How long a domain's route may be stale on another pod (the migrate task waits it out). */
    public Duration cacheTtl() {
        return ttl;
    }

    public Route route(UUID domainId) {
        Cached cached = cache.get(domainId);
        if (cached != null && cached.expiresAt() > System.nanoTime()) {
            return cached.route();
        }
        DomainStorageProvider.Routing routing = QuarkusTransaction.requiringNew().call(() -> storage.getRouting(domainId));
        Route route = new Route(routing.storage().map(s -> build(s.storageClass(), s.settings(), secrets(domainId, s))).orElse(null),
                routing.redirectToObjectStorage());
        cache.put(domainId, new Cached(route, System.nanoTime() + ttl.toNanos()));
        return route;
    }

    /** Forgets a domain's route after this pod changed its storage. */
    public void invalidate(UUID domainId) {
        cache.remove(domainId);
    }

    /** The context a domain's storage secrets are sealed under: they open only for that domain. */
    public static String secretContext(UUID domainId) {
        return "domain-storage:" + domainId;
    }

    /** A domain's secret settings, opened. */
    public Map<String, String> secrets(UUID domainId, DomainStorageProvider.Stored stored) {
        return stored.secret()
                .map(sealed -> JSON.readValue(new String(box.open(sealed, secretContext(domainId)), StandardCharsets.UTF_8),
                        new TypeReference<Map<String, String>>() {}))
                .orElse(Map.of());
    }

    /**
     * A store for a class and its settings (pulp's {@code create_storage}): a directory, an S3
     * bucket or an Azure container. Remote ones go through the egress client.
     */
    public FileStore build(String storageClass, Map<String, Object> settings, Map<String, String> secrets) {
        Duration timeout = s3.timeout();
        return switch (storageClass) {
            case StorageBackends.FILE_SYSTEM -> new FilesystemFileStore(Path.of(string(settings, "location", "")),
                    integer(settings, "file_permissions_mode"), integer(settings, "directory_permissions_mode"));
            case StorageBackends.S3 -> {
                String region = Optional.ofNullable(string(settings, "region_name", null)).orElse("us-east-1");
                String endpoint = Optional.ofNullable(string(settings, "endpoint_url", null)).orElse("https://s3." + region + ".amazonaws.com");
                Integer expire = integer(settings, "querystring_expire");
                yield new S3FileStore(new S3Settings(endpoint, string(settings, "bucket_name", ""), region,
                        Optional.ofNullable(secrets.get("access_key")), Optional.ofNullable(secrets.get("secret_key")), timeout,
                        Duration.ofSeconds(expire == null ? 3600 : expire)), egress.client());
            }
            case StorageBackends.AZURE -> {
                Object ssl = settings.get("azure_ssl");
                String endpoint = AzureFileStore.endpoint(secrets.get("account_name"), ssl == null || Boolean.TRUE.equals(ssl),
                        Optional.ofNullable(string(settings, "endpoint_suffix", null)).orElse("core.windows.net"), secrets.get("connection_string"));
                Integer expiration = integer(settings, "expiration_secs");
                Integer seconds = integer(settings, "timeout");
                yield new AzureFileStore(new AzureFileStore.Settings(endpoint, secrets.get("account_name"), secrets.get("account_key"),
                        string(settings, "azure_container", ""), Duration.ofSeconds(expiration == null ? 3600 : expiration),
                        seconds == null ? timeout : Duration.ofSeconds(seconds)), egress.client());
            }
            default -> throw new IllegalStateException("unknown storage class: " + storageClass);
        };
    }

    private static String string(Map<String, Object> settings, String name, String fallback) {
        Object value = settings.get(name);
        return value == null ? fallback : value.toString();
    }

    private static Integer integer(Map<String, Object> settings, String name) {
        Object value = settings.get(name);
        return value instanceof Number n ? n.intValue() : value == null ? null : Integer.valueOf(value.toString());
    }
}
