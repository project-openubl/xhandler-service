package io.github.projectopenubl.xhandler.security.policy;

import io.github.projectopenubl.xhandler.managers.RoleAssignmentManager;
import io.github.projectopenubl.xhandler.security.LockedRole;
import io.github.projectopenubl.xhandler.security.Permission.Model;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import java.util.List;

/**
 * pulpcore's creation hooks (models/access_policy.py, AutoAddObjPermsMixin): after a viewset creates
 * an object, its policy's hooks give object-level roles on it — {@code add_roles_for_object_creator}
 * to the caller, {@code add_roles_for_users} / {@code add_roles_for_groups} to named principals.
 */
@ApplicationScoped
public class CreationHooks {

    private final AccessPolicyStore store;
    private final RoleAssignmentManager assignments;

    public CreationHooks(AccessPolicyStore store, RoleAssignmentManager assignments) {
        this.store = store;
        this.assignments = assignments;
    }

    @Transactional(Transactional.TxType.MANDATORY)
    public void afterCreate(String viewset, Model model, Object objectId) {
        for (AccessPolicy.CreationHook hook : store.policy(viewset).creationHooks()) {
            List<String> roles = names(hook.parameters().get("roles"));
            switch (hook.function()) {
                case "add_roles_for_object_creator" -> roles.forEach(r -> assignments.assignToCaller(r, model, objectId));
                case "add_roles_for_users" -> names(hook.parameters().get("users"))
                        .forEach(u -> roles.forEach(r -> assignments.assignToUser(u, r, model, objectId)));
                case "add_roles_for_groups" -> names(hook.parameters().get("groups"))
                        .forEach(g -> roles.forEach(r -> assignments.assignToGroup(g, r, model, objectId)));
                default -> throw new IllegalStateException("unknown creation hook " + hook.function());
            }
        }
    }

    /**
     * A task dispatched by the caller: the tasks policy's creation hooks (pulp's Task is an
     * AutoAddObjPermsMixin model) and pulp's {@code task_user_dispatcher} on it.
     */
    @Transactional(Transactional.TxType.MANDATORY)
    public void afterDispatch(Object taskId) {
        afterCreate("tasks", Model.TASK, taskId);
        assignments.assignToCaller(LockedRole.TASK_USER_DISPATCHER.roleName(), Model.TASK, taskId);
    }

    private static List<String> names(Object value) {
        if (value == null) {
            return List.of();
        }
        if (value instanceof String s) {
            return List.of(s);
        }
        return ((List<?>) value).stream().map(String::valueOf).toList();
    }
}
