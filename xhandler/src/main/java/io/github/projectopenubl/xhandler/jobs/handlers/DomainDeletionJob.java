package io.github.projectopenubl.xhandler.jobs.handlers;

import io.github.projectopenubl.xhandler.files.FileStore;
import io.github.projectopenubl.xhandler.jobs.JobContext;
import io.github.projectopenubl.xhandler.jobs.JobHandler;
import io.github.projectopenubl.xhandler.models.DomainExitProvider;
import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jboss.logging.Logger;

/**
 * Deletes the data of domains whose exit period is over (daily): every file under the domain's
 * storage prefix (referenced or not), then every row, keeping the domain row without personal
 * data and the evidence in {@code domain_deletion}.
 */
@ApplicationScoped
public class DomainDeletionJob implements JobHandler {
    private final DomainExitProvider exits;
    private final FileStore files;

    public DomainDeletionJob(DomainExitProvider exits, FileStore files) {
        this.exits = exits;
        this.files = files;
    }

    @Override
    public String name() {
        return "domains.exit-deletion";
    }

    @Override
    public Map<String, Object> run(JobContext context) {
        List<UUID> due = QuarkusTransaction.requiringNew().call(exits::getDomainsToDelete);
        int deleted = 0;
        for (UUID domainId : due) {
            int filesDeleted = 0;
            for (String key : files.list(FileStore.keyOf(domainId, ""))) {
                files.delete(key);
                filesDeleted++;
            }
            int count = filesDeleted;
            String counts = QuarkusTransaction.requiringNew().call(() -> exits.purgeDomain(domainId, count));
            Logger.getLogger("xhandler.audit.platform").infof("domain %s deleted after its exit period: %s, %d files", domainId, counts, count);
            deleted++;
        }
        return Map.of("deleted", deleted);
    }
}
