package io.github.projectopenubl.xhandler.managers;

import io.github.projectopenubl.xhandler.files.DomainStores;
import io.github.projectopenubl.xhandler.files.FileStore;
import io.github.projectopenubl.xhandler.models.DomainExitProvider;
import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.UUID;
import org.jboss.logging.Logger;

/**
 * Deletes a domain for good, as pulpcore (DESIGN.md §13): every file under its storage prefix,
 * then every row, the domain row included. Runs outside any transaction: files first, so a crash
 * leaves the rows (the domain still {@code deleting}) and running the job again finishes it.
 */
@ApplicationScoped
public class DomainDeletionManager {

    private static final Logger AUDIT = Logger.getLogger("xhandler.audit.platform");

    private final DomainExitProvider exits;
    private final FileStore files;
    private final DomainStores stores;

    public DomainDeletionManager(DomainExitProvider exits, FileStore files, DomainStores stores) {
        this.exits = exits;
        this.files = files;
        this.stores = stores;
    }

    /** Deletes the deleting domain's files and rows. */
    public void purge(UUID domainId) {
        int filesDeleted = 0;
        for (String key : files.list(FileStore.keyOf(domainId, ""))) {
            files.delete(key);
            filesDeleted++;
        }
        // Files first, from the domain's own bucket if it has one (its settings go with the rows)
        String counts = QuarkusTransaction.requiringNew().call(() -> exits.purgeDomain(domainId));
        stores.invalidate(domainId);
        AUDIT.infof("domain %s deleted: %s, %d files", domainId, counts, filesDeleted);
    }
}
