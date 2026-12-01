package io.github.projectopenubl.xhandler.jobs.handlers;

import io.github.projectopenubl.xhandler.files.DomainStores;
import io.github.projectopenubl.xhandler.files.FileStore;
import io.github.projectopenubl.xhandler.jobs.JobContext;
import io.github.projectopenubl.xhandler.jobs.JobHandler;
import io.github.projectopenubl.xhandler.managers.AuditManager;
import io.github.projectopenubl.xhandler.managers.DomainStorageManager;
import io.github.projectopenubl.xhandler.security.DomainAccess;
import io.github.projectopenubl.xhandler.security.DomainScope;
import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * pulpcore's migrate_backend task (tasks/migrate.py, DESIGN.md §6): copies every file under the
 * domain's prefix that the new storage lacks, again until a pass finds nothing new, then switches
 * the domain to it. The task holds the domain exclusively, so the domain's other tasks wait. Files
 * are content-addressed: a copy is the same key with the same bytes. After the switch, once other
 * pods' cached routes expire, one more pass copies what they still wrote to the old storage. The old
 * files stay (as pulp's).
 */
@ApplicationScoped
public class DomainMigrateJob implements JobHandler {

    public static final String NAME = "domains.migrate";

    private final DomainStores stores;
    private final DomainStorageManager storage;
    private final DomainAccess access;
    private final AuditManager auditor;

    public DomainMigrateJob(DomainStores stores, DomainStorageManager storage, DomainAccess access, AuditManager auditor) {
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
        UUID domainId = context.uuidArg("domain_id");
        DomainStorageManager.Spec spec = QuarkusTransaction.requiringNew().call(() -> storage.fromArgs(domainId, context.args().get("storage")));
        stores.invalidate(domainId);
        DomainStores.Route route = stores.route(domainId);
        FileStore source = route.store() == null ? stores.installation() : route.store();
        FileStore target = stores.build(spec.storageClass(), spec.settings(), spec.secrets());
        String prefix = FileStore.keyOf(domainId, "");
        int copied = 0;
        int pass;
        do {
            pass = copy(source, target, domainId, prefix);
            copied += pass;
        } while (pass > 0);
        int total = copied;
        QuarkusTransaction.requiringNew().run(() -> {
            DomainScope scope = access.enterAsPlatform(domainId);
            storage.apply(domainId, spec);
            auditor.record(scope, "domain.migrated", "domain", domainId, Map.of("copied", total, "storage_class", spec.storageClass()));
        });
        // Another pod may route by a cached (pre-switch) entry until it expires: copy what it wrote meanwhile
        Thread.sleep(stores.cacheTtl().toMillis() + 1000);
        copied += copy(source, target, domainId, prefix);
        return Map.of("copied", copied);
    }

    private static int copy(FileStore source, FileStore target, UUID domainId, String prefix) {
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
        return copied;
    }
}
