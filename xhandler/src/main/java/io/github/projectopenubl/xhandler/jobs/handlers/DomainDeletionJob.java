package io.github.projectopenubl.xhandler.jobs.handlers;

import io.github.projectopenubl.xhandler.jobs.JobContext;
import io.github.projectopenubl.xhandler.jobs.JobHandler;
import io.github.projectopenubl.xhandler.managers.DomainDeletionManager;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.Map;
import java.util.UUID;

/**
 * Deletes one domain for good (pulpcore's domain delete task): enqueued by {@code DELETE
 * /domains/{domain}} as a platform job, since a job of the domain would be among the rows it
 * deletes, with the domain as its exclusive resource.
 */
@ApplicationScoped
public class DomainDeletionJob implements JobHandler {

    public static final String NAME = "domains.delete";

    private final DomainDeletionManager deletion;

    public DomainDeletionJob(DomainDeletionManager deletion) {
        this.deletion = deletion;
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public Map<String, Object> run(JobContext context) {
        UUID domainId = context.uuidArg("domain_id");
        deletion.purge(domainId);
        return Map.of("domain_id", domainId.toString());
    }
}
