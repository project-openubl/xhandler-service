package io.github.projectopenubl.xhandler.jobs.handlers;

import io.github.projectopenubl.xhandler.jobs.JobContext;
import io.github.projectopenubl.xhandler.jobs.JobHandler;
import io.github.projectopenubl.xhandler.managers.DomainDeletionManager;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.Map;
import java.util.UUID;

/**
 * Deletes one domain for good (pulpcore's domain delete task): enqueued by {@code DELETE
 * /domains/{pk}} as a task in the request's domain (the default domain when asked from the domain
 * itself, since a task of the domain would be among the rows it
 * deletes), with the domain as its exclusive resource. Fails with XH0029 while it has companies.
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
