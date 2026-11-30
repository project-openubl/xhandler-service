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
 * directory) and each domain's own S3 bucket, as pulpcore's per-domain storage. A domain's store is
 * built from its settings (secrets opened with the SecretBox) and cached for {@code
 * xhandler.storage.domain-cache-ttl}, like pulp's {@code storages} cache: another pod's change shows
 * here within that time; this pod's own changes drop the entry at once ({@link #invalidate}).
 * Tenant buckets are reached through the egress client (DESIGN.md §16).
 */
@ApplicationScoped
public class DomainStores {

    private static final JsonMapper JSON = JsonMapper.builderWithJackson2Defaults().build();

    /**
     * How files of a domain are stored now: {@code current} null is the installation's store; while
     * migrating, new files go to {@code target} (null: the installation's) and reads fall back to
     * {@code current}.
     */
    public record Route(S3FileStore current, boolean migrating, FileStore target, boolean redirectToObjectStorage) {}

    private record Cached(Route route, long expiresAt) {}

    private final FileStore installation;
    private final DomainStorageProvider storage;
    private final SecretBox box;
    private final Egress egress;
    private final Duration ttl;
    private final Duration timeout;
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
        this.storage = storage;
        this.box = box;
        this.egress = egress;
        this.ttl = ttl;
        this.timeout = s3.timeout();
    }

    /** The installation's store: domains without their own storage, platform files, /status health. */
    public FileStore installation() {
        return installation;
    }

    /** How long a domain's route may be stale on another pod (the migrate job waits it out). */
    public Duration cacheTtl() {
        return ttl;
    }

    public Route route(UUID domainId) {
        Cached cached = cache.get(domainId);
        if (cached != null && cached.expiresAt() > System.nanoTime()) {
            return cached.route();
        }
        DomainStorageProvider.Routing routing = QuarkusTransaction.requiringNew().call(() -> storage.getRouting(domainId));
        Route route = new Route(
                routing.current().map(slot -> s3(domainId, slot)).orElse(null),
                routing.target().isPresent(),
                routing.target().filter(slot -> "s3".equals(slot.storageClass())).map(slot -> (FileStore) s3(domainId, slot)).orElse(null),
                routing.redirectToObjectStorage());
        cache.put(domainId, new Cached(route, System.nanoTime() + ttl.toNanos()));
        return route;
    }

    /** Forgets a domain's route after this pod changed its storage. */
    public void invalidate(UUID domainId) {
        cache.remove(domainId);
    }

    /** A store on S3 settings a domain gave (tenant input: through the egress client). */
    public S3FileStore tenantStore(S3Settings settings) {
        return new S3FileStore(settings, egress.client());
    }

    /** The context a domain's storage secret is sealed under: it opens only for that domain. */
    public static String secretContext(UUID domainId) {
        return "domain-storage:" + domainId;
    }

    private S3FileStore s3(UUID domainId, DomainStorageProvider.Slot slot) {
        Map<String, String> secret = slot.secret()
                .map(sealed -> JSON.readValue(new String(box.open(sealed, secretContext(domainId)), StandardCharsets.UTF_8),
                        new TypeReference<Map<String, String>>() {}))
                .orElse(Map.of());
        return tenantStore(new S3Settings(slot.settings().get("endpoint"), slot.settings().get("bucket"),
                slot.settings().getOrDefault("region", "us-east-1"), Optional.ofNullable(secret.get("access_key")),
                Optional.ofNullable(secret.get("secret_key")), timeout));
    }
}
