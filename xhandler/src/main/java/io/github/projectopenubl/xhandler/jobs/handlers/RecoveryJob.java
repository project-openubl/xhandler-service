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
 * Hourly: enqueues again the operations whose job is gone (it failed, or the pod died before it
 * ran): every domain still {@code deleting}, every company still marked deleted, and every
 * storage migration still pending (a domain with a target storage).
 */
@ApplicationScoped
public class RecoveryJob implements JobHandler {

    public static final String NAME = "operations.recover";

    private final DomainExitProvider exits;
    private final JobStore jobStore;
    private final Jobs jobs;
    private final DomainAccess access;

    public RecoveryJob(DomainExitProvider exits, JobStore jobStore, Jobs jobs, DomainAccess access) {
        this.exits = exits;
        this.jobStore = jobStore;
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
                if (p.companyId() == null) {
                    jobStore.enqueuePlatform(DomainDeletionJob.NAME, 2, Map.of("domain_id", p.domainId().toString()),
                            List.of(io.github.projectopenubl.xhandler.utils.Prn.domain(p.domainId())));
                } else {
                    access.enterAsPlatform(p.domainId());
                    jobs.enqueue(DomainScope.platform(p.domainId(), Actor.PLATFORM), CompanyDeletionJob.NAME, 3,
                            Map.of("company_id", p.companyId().toString()), List.of(io.github.projectopenubl.xhandler.utils.Prn.company(p.companyId())), null);
                }
            });
        }
        // A storage migration whose job failed: the domain keeps routing new files to the target
        List<UUID> migrations = QuarkusTransaction.requiringNew().call(exits::getPendingMigrations);
        for (UUID domainId : migrations) {
            QuarkusTransaction.requiringNew().run(() -> {
                access.enterAsPlatform(domainId);
                jobs.enqueue(DomainScope.platform(domainId, Actor.PLATFORM), DomainMigrateJob.NAME, 3, Map.of(),
                        List.of(io.github.projectopenubl.xhandler.utils.Prn.domain(domainId)), null);
            });
        }
        return Map.of("enqueued", pending.size(), "migrations", migrations.size());
    }
}
