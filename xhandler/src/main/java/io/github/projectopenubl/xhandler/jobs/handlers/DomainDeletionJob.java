package io.github.projectopenubl.xhandler.jobs.handlers;

import io.github.projectopenubl.xhandler.jobs.JobContext;
import io.github.projectopenubl.xhandler.jobs.JobHandler;
import io.github.projectopenubl.xhandler.managers.DomainDeletionManager;
import io.github.projectopenubl.xhandler.models.DomainExitProvider;
import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Deletes the data of every domain due for deletion: those whose exit period is over (the daily
 * schedule) and those deleted through the API ({@code deleting}, enqueued by the request).
 */
@ApplicationScoped
public class DomainDeletionJob implements JobHandler {
    private final DomainExitProvider exits;
    private final DomainDeletionManager deletion;

    public DomainDeletionJob(DomainExitProvider exits, DomainDeletionManager deletion) {
        this.exits = exits;
        this.deletion = deletion;
    }

    @Override
    public String name() {
        return "domains.exit-deletion";
    }

    @Override
    public Map<String, Object> run(JobContext context) {
        List<UUID> due = QuarkusTransaction.requiringNew().call(exits::getDomainsToDelete);
        for (UUID domainId : due) {
            deletion.purge(domainId, "when due");
        }
        return Map.of("deleted", due.size());
    }
}
