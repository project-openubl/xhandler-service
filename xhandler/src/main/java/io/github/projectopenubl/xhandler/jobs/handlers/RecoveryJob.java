package io.github.projectopenubl.xhandler.jobs.handlers;

import io.github.projectopenubl.xhandler.jobs.JobContext;
import io.github.projectopenubl.xhandler.jobs.JobHandler;
import io.github.projectopenubl.xhandler.jobs.JobStore;
import io.github.projectopenubl.xhandler.jobs.Jobs;
import io.github.projectopenubl.xhandler.models.DomainExitProvider;
import io.github.projectopenubl.xhandler.security.Actor;
import io.github.projectopenubl.xhandler.security.DomainAccess;
import io.github.projectopenubl.xhandler.security.DomainScope;
import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Hourly: enqueues again the company deletions whose task is gone (it failed, or the pod died
 * before it ran): every company still marked deleted. Domains have none, as pulpcore: a failed
 * domain delete or migrate task leaves the domain as it was.
 */
@ApplicationScoped
public class RecoveryJob implements JobHandler {

    public static final String NAME = "operations.recover";

    private final DomainExitProvider exits;
    private final Jobs jobs;
    private final DomainAccess access;

    public RecoveryJob(DomainExitProvider exits, Jobs jobs, DomainAccess access) {
        this.exits = exits;
        this.jobs = jobs;
        this.access = access;
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public Map<String, Object> run(JobContext context) {
        List<DomainExitProvider.PendingDeletion> pending = QuarkusTransaction.requiringNew().call(exits::getPendingDeletions);
        for (DomainExitProvider.PendingDeletion p : pending) {
            QuarkusTransaction.requiringNew().run(() -> {
                access.enterAsPlatform(p.domainId());
                jobs.enqueue(DomainScope.platform(p.domainId(), Actor.PLATFORM), CompanyDeletionJob.NAME, 3,
                        Map.of("company_id", p.companyId().toString()), List.of(io.github.projectopenubl.xhandler.utils.Prn.company(p.companyId())), null);
            });
        }
        return Map.of("enqueued", pending.size());
    }
}
