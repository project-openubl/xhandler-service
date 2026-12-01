package io.github.projectopenubl.xhandler.jobs.handlers;

import io.github.projectopenubl.xhandler.security.Permission;
import io.github.projectopenubl.xhandler.security.Rbac;
import java.util.UUID;
import tools.jackson.databind.JsonNode;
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

/** pulpcore's purge task: deletes the domain's finished tasks, finished before a moment, that its dispatcher may delete. */
@ApplicationScoped
public class TaskPurge implements JobHandler {

    public static final String NAME = "tasks.purge";

    private final DomainAccess access;
    private final JobProvider jobProvider;
    private final Rbac rbac;

    public TaskPurge(DomainAccess access, JobProvider jobProvider, Rbac rbac) {
        this.access = access;
        this.jobProvider = jobProvider;
        this.rbac = rbac;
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
        JsonNode user = context.args().get("user_id");
        UUID userId = user == null || user.isNull() ? null : UUID.fromString(user.asString());
        JsonNode superuser = context.args().get("superuser");
        int purged = QuarkusTransaction.requiringNew().call(() -> {
            // pulp's get_objects_for_user(user, "core.delete_task"): only what the dispatcher may delete
            Rbac.Scope scope = rbac.scopeFor(userId, superuser != null && superuser.asBoolean(), Permission.DELETE_TASK,
                    context.domainId());
            if (!scope.all() && scope.ids().isEmpty()) {
                return 0;
            }
            access.enterAsPlatform(context.domainId());
            return jobProvider.purgeTasks(before, states, scope.all() ? null : List.copyOf(scope.ids()));
        });
        return Map.of("purged", purged);
    }
}
