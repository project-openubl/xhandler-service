package io.github.projectopenubl.xhandler.jobs.handlers;

import io.github.projectopenubl.xhandler.files.DomainStores;
import io.github.projectopenubl.xhandler.files.FileStore;
import io.github.projectopenubl.xhandler.jobs.JobContext;
import io.github.projectopenubl.xhandler.jobs.JobHandler;
import io.github.projectopenubl.xhandler.managers.AuditManager;
import io.github.projectopenubl.xhandler.models.DomainStorageProvider;
import io.github.projectopenubl.xhandler.security.DomainAccess;
import io.github.projectopenubl.xhandler.security.DomainScope;
import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Moves a domain's files to the storage {@code POST /domains/{domain}/migrate} recorded as its
 * target, as pulpcore's domain migration task (DESIGN.md §6): it waits until every pod routes new
 * files to the target (the route cache's lifetime), copies every object under the domain's prefix
 * that the target lacks, and switches the domain to it. Files are content-addressed, so a copy is
 * the same key with the same bytes. The old files stay where they were. It doesn't stop on a
 * cancel: new files already went to the target, so stopping halfway would hide them.
 */
@ApplicationScoped
public class DomainMigrateJob implements JobHandler {
    public static final String NAME = "domains.migrate";

    private final DomainStores stores;
    private final DomainStorageProvider storage;
    private final DomainAccess access;
    private final AuditManager auditor;

    public DomainMigrateJob(DomainStores stores, DomainStorageProvider storage, DomainAccess access, AuditManager auditor) {
        this.stores = stores;
        this.storage = storage;
        this.access = access;
        this.auditor = auditor;
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public Map<String, Object> run(JobContext context) throws InterruptedException {
        // The domain the task works on (a task runs in the request's domain, often the default one)
        UUID domainId = context.args().hasNonNull("domain_id") ? context.uuidArg("domain_id") : context.domainId();
        stores.invalidate(domainId);
        // Another pod may route by a cached (pre-migration) entry until it expires: let those writes land first
        Thread.sleep(stores.cacheTtl().toMillis() + 1000);
        DomainStores.Route route = stores.route(domainId);
        if (!route.migrating()) {
            return Map.of("copied", 0, "skipped", "no migration pending");
        }
        FileStore source = route.current() == null ? stores.installation() : route.current();
        FileStore target = route.target() == null ? stores.installation() : route.target();
        String prefix = FileStore.keyOf(domainId, "");
        Set<String> present = new HashSet<>(target.list(prefix));
        int copied = 0;
        for (String key : source.list(prefix)) {
            if (present.contains(key)) {
                continue;
            }
            FileStore.Stored stored = target.put(domainId, source.get(key));
            if (!stored.key().equals(key)) {
                throw new IllegalStateException("migrated file changed key: " + key + " -> " + stored.key());
            }
            copied++;
        }
        int total = copied;
        QuarkusTransaction.requiringNew().run(() -> {
            DomainScope scope = access.enterAsPlatform(domainId);
            storage.promoteTarget();
            auditor.record(scope, "domain.migrated", "domain", domainId, Map.of("copied", total));
        });
        stores.invalidate(domainId);
        return Map.of("copied", copied);
    }
}
