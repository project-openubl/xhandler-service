package io.github.projectopenubl.xhandler.managers;

import io.github.projectopenubl.xhandler.files.DomainStores;
import io.github.projectopenubl.xhandler.files.FileStore;
import io.github.projectopenubl.xhandler.jobs.XhException;
import io.github.projectopenubl.xhandler.models.DomainExitProvider;
import io.github.projectopenubl.xhandler.security.DomainAccess;
import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.PersistenceException;
import java.util.UUID;
import org.jboss.logging.Logger;

/**
 * Deletes a domain for good, as pulpcore's domain delete task (DESIGN.md §13): refused while it
 * still has companies (pulp's PROTECT foreign keys: the task fails with {@code XH0029}); otherwise
 * every file under its storage prefix, then every row, the domain row included. Runs outside any
 * transaction: files first, so a crash leaves the rows and deleting again finishes it.
 */
@ApplicationScoped
public class DomainDeletionManager {

    private static final Logger AUDIT = Logger.getLogger("xhandler.audit.platform");

    private final DomainExitProvider exits;
    private final FileStore files;
    private final DomainStores stores;
    private final DomainAccess access;

    public DomainDeletionManager(DomainExitProvider exits, FileStore files, DomainStores stores, DomainAccess access) {
        this.exits = exits;
        this.files = files;
        this.stores = stores;
        this.access = access;
    }

    /** Deletes the domain's files and rows; {@link XhException} {@code XH0029} while companies remain. */
    public void purge(UUID domainId) {
        boolean protectedByCompanies = QuarkusTransaction.requiringNew().call(() -> {
            access.enterAsPlatform(domainId);
            return exits.hasCompanies(domainId);
        });
        if (protectedByCompanies) {
            throw protectedResource(domainId);
        }
        int filesDeleted = 0;
        for (String key : files.list(FileStore.keyOf(domainId, ""))) {
            files.delete(key);
            filesDeleted++;
        }
        String counts;
        try {
            counts = QuarkusTransaction.requiringNew().call(() -> exits.purgeDomain(domainId));
        } catch (PersistenceException e) {
            // A company created meanwhile (the database refuses with P0029)
            if (String.valueOf(e.getMessage()).contains("still has companies")) {
                throw protectedResource(domainId);
            }
            throw e;
        }
        stores.invalidate(domainId);
        AUDIT.infof("domain %s deleted: %s, %d files", domainId, counts, filesDeleted);
    }

    private static XhException protectedResource(UUID domainId) {
        return new XhException(XhException.PROTECTED_RESOURCE,
                "No se puede eliminar el dominio porque aún tiene empresas: elimínelas primero (" + domainId + ").");
    }
}
