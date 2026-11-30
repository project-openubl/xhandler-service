package io.github.projectopenubl.xhandler.managers;

import io.github.projectopenubl.xhandler.files.FileStore;
import io.github.projectopenubl.xhandler.models.DomainExitProvider;
import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.UUID;
import org.jboss.logging.Logger;

/**
 * Deletes a domain that is due for deletion (DESIGN.md §13): every file under its storage prefix
 * (referenced or not), then every row, keeping the domain row without personal data and the
 * evidence in {@code domain_deletion}. Runs outside any transaction: files first, so a crash
 * leaves the rows and a later run (the daily {@code domains.exit-deletion}) finishes the work.
 */
@ApplicationScoped
public class DomainDeletionManager {

    private static final Logger AUDIT = Logger.getLogger("xhandler.audit.platform");

    private final DomainExitProvider exits;
    private final FileStore files;

    public DomainDeletionManager(DomainExitProvider exits, FileStore files) {
        this.exits = exits;
        this.files = files;
    }

    /** Deletes the domain's files and rows; {@code reason} goes to the platform audit log. */
    public void purge(UUID domainId, String reason) {
        int filesDeleted = 0;
        for (String key : files.list(FileStore.keyOf(domainId, ""))) {
            files.delete(key);
            filesDeleted++;
        }
        int count = filesDeleted;
        String counts = QuarkusTransaction.requiringNew().call(() -> exits.purgeDomain(domainId, count));
        AUDIT.infof("domain %s deleted %s: %s, %d files", domainId, reason, counts, count);
    }
}
