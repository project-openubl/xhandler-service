package io.github.projectopenubl.xhandler.jobs.handlers;

import io.github.projectopenubl.xhandler.jobs.JobContext;
import io.github.projectopenubl.xhandler.jobs.JobHandler;
import io.github.projectopenubl.xhandler.models.JobProvider;
import io.github.projectopenubl.xhandler.security.DomainAccess;
import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.enterprise.context.ApplicationScoped;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** pulpcore's purge task: deletes the domain's finished tasks that finished before a moment. */
@ApplicationScoped
public class TaskPurge implements JobHandler {

    public static final String NAME = "tasks.purge";

    private final DomainAccess access;
    private final JobProvider jobProvider;

    public TaskPurge(DomainAccess access, JobProvider jobProvider) {
        this.access = access;
        this.jobProvider = jobProvider;
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public Map<String, Object> run(JobContext context) {
        Instant before = Instant.parse(context.args().get("finished_before").asString());
        List<String> states = new ArrayList<>();
        context.args().get("states").forEach(s -> states.add(s.asString()));
        int purged = QuarkusTransaction.requiringNew().call(() -> {
            access.enterAsPlatform(context.domainId());
            return jobProvider.purgeTasks(before, states);
        });
        return Map.of("purged", purged);
    }
}
