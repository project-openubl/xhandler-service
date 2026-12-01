package io.github.projectopenubl.xhandler.jobs.handlers;

import io.github.projectopenubl.xhandler.jobs.JobContext;
import io.github.projectopenubl.xhandler.jobs.JobHandler;
import io.github.projectopenubl.xhandler.managers.CompanyDeletionManager;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.Map;
import java.util.UUID;

/**
 * Deletes one company for good with its data (pulpcore's repository delete task): enqueued by
 * {@code DELETE …/companies/{id}} in the company's domain, with the company as its exclusive
 * resource; {@code operations.recover} enqueues it again if it failed.
 */
@ApplicationScoped
public class CompanyDeletionJob implements JobHandler {

    public static final String NAME = "companies.delete";

    private final CompanyDeletionManager deletion;

    public CompanyDeletionJob(CompanyDeletionManager deletion) {
        this.deletion = deletion;
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public Map<String, Object> run(JobContext context) {
        UUID companyId = context.uuidArg("company_id");
        deletion.purge(context.domainId(), companyId);
        return Map.of("company_id", companyId.toString());
    }
}
