package io.github.projectopenubl.xhandler.managers;

import io.github.projectopenubl.xhandler.files.FileStore;
import io.github.projectopenubl.xhandler.keys.KeyVault;
import io.github.projectopenubl.xhandler.models.CompanyProvider;
import io.github.projectopenubl.xhandler.models.DomainExitProvider;
import io.github.projectopenubl.xhandler.security.DomainAccess;
import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.jboss.logging.Logger;

/**
 * Deletes a company for good with its data, as pulpcore deletes a repository (DESIGN.md §6): its
 * rows go in one transaction ({@code purge_company}), then the files only it referenced (files are
 * content-addressed per domain, so a key another row still uses stays) and its private keys in
 * the vault. Runs outside any transaction: a crash after the rows commit leaves orphan files at
 * worst, never a row pointing at a missing file.
 */
@ApplicationScoped
public class CompanyDeletionManager {

    private static final Logger AUDIT = Logger.getLogger("xhandler.audit.platform");
    private static final Logger LOG = Logger.getLogger(CompanyDeletionManager.class);

    private final DomainAccess access;
    private final CompanyProvider companies;
    private final DomainExitProvider exits;
    private final FileStore files;
    private final KeyVault vault;

    public CompanyDeletionManager(DomainAccess access, CompanyProvider companies, DomainExitProvider exits, FileStore files, KeyVault vault) {
        this.access = access;
        this.companies = companies;
        this.exits = exits;
        this.files = files;
        this.vault = vault;
    }

    private record Purged(String counts, Set<String> orphanFiles, List<String> keyRefs) {}

    /** Deletes the deleted company's rows, then the files and keys nothing else uses. */
    public void purge(UUID domainId, UUID companyId) {
        Purged purged = QuarkusTransaction.requiringNew().call(() -> {
            access.enterAsPlatform(domainId);
            Set<String> fileRefs = new LinkedHashSet<>(companies.getFileRefs(domainId, companyId));
            List<String> keyRefs = companies.getKeyRefs(domainId, companyId);
            String counts = companies.purgeCompany(domainId, companyId);
            // Content-addressed: a file another row of the domain still references stays
            fileRefs.removeAll(exits.getDomainFileRefs(domainId));
            return new Purged(counts, fileRefs, keyRefs);
        });
        int filesDeleted = 0;
        for (String key : purged.orphanFiles()) {
            try {
                files.delete(key);
                filesDeleted++;
            } catch (RuntimeException e) {
                LOG.warnf(e, "company %s deleted; its file %s stays as an orphan", companyId, key);
            }
        }
        for (String keyRef : purged.keyRefs()) {
            try {
                vault.deletePrivateKey(keyRef);
            } catch (RuntimeException e) {
                LOG.warnf(e, "company %s deleted; a private key of it couldn't be deleted from the vault", companyId);
            }
        }
        AUDIT.infof("company %s of domain %s deleted: %s, %d files, %d keys", companyId, domainId, purged.counts(), filesDeleted,
                purged.keyRefs().size());
    }
}
