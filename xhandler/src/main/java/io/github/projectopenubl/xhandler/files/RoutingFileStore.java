package io.github.projectopenubl.xhandler.files;

import java.net.URI;
import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * The {@link FileStore} the app uses: each key goes to its domain's store ({@code
 * domain/<id>/…}, see {@link DomainStores}); anything else to the installation's. While a domain
 * migrates, new files go to the target and reads fall back to the current store, so nothing is
 * refused and nothing written meanwhile is lost (pulpcore's migrate keeps the domain read-only).
 */
public class RoutingFileStore implements FileStore {

    /** How long a presigned download link works (redirect_to_object_storage). */
    static final Duration DOWNLOAD_TTL = Duration.ofMinutes(5);

    private final DomainStores stores;

    public RoutingFileStore(DomainStores stores) {
        this.stores = stores;
    }

    @Override
    public Stored put(UUID domainId, byte[] content) {
        DomainStores.Route route = stores.route(domainId);
        return writeStore(route).put(domainId, content);
    }

    @Override
    public byte[] get(String key) {
        UUID domainId = domainOf(key);
        if (domainId == null) {
            return stores.installation().get(key);
        }
        DomainStores.Route route = stores.route(domainId);
        FileStore current = currentStore(route);
        if (route.migrating()) {
            try {
                return writeStore(route).get(key);
            } catch (RuntimeException notThereYet) {
                return current.get(key);
            }
        }
        return current.get(key);
    }

    @Override
    public void delete(String key) {
        UUID domainId = domainOf(key);
        if (domainId == null) {
            stores.installation().delete(key);
            return;
        }
        DomainStores.Route route = stores.route(domainId);
        currentStore(route).delete(key);
        if (route.migrating()) {
            writeStore(route).delete(key);
        }
    }

    @Override
    public List<String> list(String prefix) {
        UUID domainId = domainOf(prefix);
        if (domainId == null) {
            return stores.installation().list(prefix);
        }
        DomainStores.Route route = stores.route(domainId);
        if (!route.migrating()) {
            return currentStore(route).list(prefix);
        }
        Set<String> keys = new LinkedHashSet<>(currentStore(route).list(prefix));
        keys.addAll(writeStore(route).list(prefix));
        return List.copyOf(keys);
    }

    @Override
    public boolean healthy() {
        return stores.installation().healthy();
    }

    @Override
    public Optional<URI> downloadUrl(String key, String fileName, String contentType) {
        UUID domainId = domainOf(key);
        if (domainId == null) {
            return Optional.empty();
        }
        DomainStores.Route route = stores.route(domainId);
        // Only a domain's own bucket, settled: the installation's may be private to the cluster
        if (route.current() == null || route.migrating() || !route.redirectToObjectStorage()) {
            return Optional.empty();
        }
        return Optional.of(route.current().presign(key, DOWNLOAD_TTL, fileName, contentType));
    }

    private FileStore currentStore(DomainStores.Route route) {
        return route.current() == null ? stores.installation() : route.current();
    }

    private FileStore writeStore(DomainStores.Route route) {
        if (!route.migrating()) {
            return currentStore(route);
        }
        return route.target() == null ? stores.installation() : route.target();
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
