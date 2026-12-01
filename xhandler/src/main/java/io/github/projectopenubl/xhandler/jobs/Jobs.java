package io.github.projectopenubl.xhandler.jobs;

import io.github.projectopenubl.xhandler.utils.Prn;
import java.util.ArrayList;
import io.github.projectopenubl.xhandler.models.JobProvider;
import io.github.projectopenubl.xhandler.models.JobModel;

import io.github.projectopenubl.xhandler.utils.Ids;
import io.github.projectopenubl.xhandler.security.DomainScope;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Creates domain jobs (reports, exports, webhooks...). SUNAT attempts are never created here: the
 * reconciler is their only creator (DESIGN.md §24.1).
 */
@ApplicationScoped
public class Jobs {

    private final JobProvider jobProvider;

    private final JobStore store;
    private final jakarta.enterprise.inject.Instance<io.github.projectopenubl.xhandler.security.policy.CreationHooks> creationHooks;

    public Jobs(JobStore store, JobProvider jobProvider,
            jakarta.enterprise.inject.Instance<io.github.projectopenubl.xhandler.security.policy.CreationHooks> creationHooks) {
        this.creationHooks = creationHooks;
        this.jobProvider = jobProvider;
        this.store = store;
    }

    /** Enqueues a task in the open domain reserving {@code resources} exclusively; see {@link #dispatch}. */
    @Transactional(Transactional.TxType.MANDATORY)
    public JobModel enqueue(DomainScope scope, String name, int priorityClass, Map<String, Object> args, List<String> resources,
            String correlationId) {
        return dispatch(scope, name, priorityClass, args, resources, List.of(), correlationId);
    }

    /**
     * pulpcore's {@code dispatch}: a task in the open domain that runs after this transaction
     * commits, once its exclusive resources are free of every holder and its shared ones of
     * exclusive holders. The domain's PRN is added as a shared resource (the database does it for
     * every task) unless it is reserved exclusively, so a task exclusive on a domain waits for its
     * other tasks. The dispatching user is recorded (pulp's task_user_dispatcher).
     */
    @Transactional(Transactional.TxType.MANDATORY)
    public JobModel dispatch(DomainScope scope, String name, int priorityClass, Map<String, Object> args, List<String> exclusive,
            List<String> shared, String correlationId) {
        JobModel job = jobProvider.newJob(Ids.newId());
        job.setDomainId(scope.domainId());
        job.setName(name);
        job.setPriorityClass((short) priorityClass);
        job.setArgs(args);
        List<String> resources = new ArrayList<>(exclusive);
        shared.forEach(r -> resources.add(Prn.shared(r)));
        String domain = Prn.domain(scope.domainId());
        if (!resources.contains(domain) && !resources.contains(Prn.shared(domain))) {
            resources.add(Prn.shared(domain));
        }
        job.setReservedResources(resources.toArray(String[]::new));
        job.setCorrelationId(correlationId);
        job.setCreatedBy(scope.actor() == null ? null : scope.actor().userId());
        job.setRunAt(Instant.now());
        job.setCreatedAt(job.getRunAt());
        job.setUpdatedAt(job.getRunAt());
        jobProvider.persist(job);
        if (job.getCreatedBy() != null) {
            creationHooks.get().afterDispatch(job.getId());
        }
        store.notifyWakeup();
        return job;
    }

    /**
     * Asks a job to stop: waiting jobs are canceled at once, running ones at their next safe point.
     * One conditional update, never a read-modify-write of the row. Returns the new state, or null.
     */
    @Transactional(Transactional.TxType.MANDATORY)
    public String cancel(UUID jobId) {
        return jobProvider.cancelDomainJob(jobId);
    }
}
