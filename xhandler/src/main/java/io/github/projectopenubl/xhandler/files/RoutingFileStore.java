package io.github.projectopenubl.xhandler.files;

import java.net.URI;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The {@link FileStore} the app uses: each key goes to its domain's store ({@code
 * domain/<id>/…}, see {@link DomainStores}); anything else to the installation's.
 */
public class RoutingFileStore implements FileStore {

    private final DomainStores stores;

    public RoutingFileStore(DomainStores stores) {
        this.stores = stores;
    }

    @Override
    public Stored put(UUID domainId, byte[] content) {
        return store(stores.route(domainId)).put(domainId, content);
    }

    @Override
    public byte[] get(String key) {
        return storeOf(key).get(key);
    }

    @Override
    public void delete(String key) {
        storeOf(key).delete(key);
    }

    @Override
    public Optional<java.time.Instant> lastModified(String key) {
        return storeOf(key).lastModified(key);
    }

    @Override
    public List<String> list(String prefix) {
        return storeOf(prefix).list(prefix);
    }

    @Override
    public boolean healthy() {
        return stores.installation().healthy();
    }

    /**
     * pulpcore's redirect_to_object_storage: a short-lived link on the domain's own object storage
     * (S3 or Azure) when the domain asks for it; the installation's may be private to the cluster.
     */
    @Override
    public Optional<URI> downloadUrl(String key, String fileName, String contentType) {
        UUID domainId = domainOf(key);
        if (domainId == null) {
            return Optional.empty();
        }
        DomainStores.Route route = stores.route(domainId);
        if (!route.redirectToObjectStorage() || !(route.store() instanceof DirectDownloads direct)) {
            return Optional.empty();
        }
        return direct.downloadTtl().map(ttl -> direct.presign(key, ttl, fileName, contentType));
    }

    private FileStore storeOf(String key) {
        UUID domainId = domainOf(key);
        return domainId == null ? stores.installation() : store(stores.route(domainId));
    }

    private FileStore store(DomainStores.Route route) {
        return route.store() == null ? stores.installation() : route.store();
    }

    /** The domain of a key or prefix ({@code domain/<uuid>/…}), or null for anything else. */
    static UUID domainOf(String key) {
        if (key == null || !key.startsWith("domain/")) {
            return null;
        }
        int end = key.indexOf('/', "domain/".length());
        String id = end < 0 ? key.substring("domain/".length()) : key.substring("domain/".length(), end);
        try {
            return UUID.fromString(id);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
