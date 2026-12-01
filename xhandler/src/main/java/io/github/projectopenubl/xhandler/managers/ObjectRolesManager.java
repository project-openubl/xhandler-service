package io.github.projectopenubl.xhandler.managers;

import io.github.projectopenubl.xhandler.models.GroupModel;
import io.github.projectopenubl.xhandler.models.GroupProvider;
import io.github.projectopenubl.xhandler.models.RoleAssignmentProvider;
import io.github.projectopenubl.xhandler.models.RoleAssignmentProvider.ObjectRole;
import io.github.projectopenubl.xhandler.models.RoleAssignmentProvider.Principal;
import io.github.projectopenubl.xhandler.models.RoleModel;
import io.github.projectopenubl.xhandler.models.RoleProvider;
import io.github.projectopenubl.xhandler.models.UserModel;
import io.github.projectopenubl.xhandler.models.UserProvider;
import io.github.projectopenubl.xhandler.representations.idm.NestedRoleRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.ObjectRolesRepresentation;
import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import io.github.projectopenubl.xhandler.security.Permission;
import io.github.projectopenubl.xhandler.security.Permission.Model;
import io.github.projectopenubl.xhandler.security.Rbac;
import io.github.projectopenubl.xhandler.utils.Ids;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * pulpcore's RolesMixin (viewsets/base.py): {@code list_roles}, {@code add_role} and {@code
 * remove_role} on one object, with NestedRoleSerializer's validation (serializers/user.py): the
 * role must carry a permission on the object's type, the users and groups must exist, and adding
 * what's there (or removing what isn't) is a 400.
 */
@ApplicationScoped
@Transactional(Transactional.TxType.MANDATORY)
public class ObjectRolesManager {

    private final RoleAssignmentProvider assignments;
    private final RoleProvider roles;
    private final UserProvider users;
    private final GroupProvider groups;
    private final IamAudit iamAudit;
    private final Rbac rbac;

    public ObjectRolesManager(RoleAssignmentProvider assignments, RoleProvider roles, UserProvider users, GroupProvider groups,
            IamAudit iamAudit, Rbac rbac) {
        this.assignments = assignments;
        this.roles = roles;
        this.users = users;
        this.groups = groups;
        this.iamAudit = iamAudit;
        this.rbac = rbac;
    }

    public ObjectRolesRepresentation list(Model model, UUID objectId) {
        Map<String, List<String>[]> byRole = new LinkedHashMap<>();
        for (ObjectRole a : assignments.getObjectRoles(model.label(), objectId.toString())) {
            @SuppressWarnings("unchecked")
            List<String>[] holders = byRole.computeIfAbsent(a.role(), r -> new List[] {new ArrayList<>(), new ArrayList<>()});
            holders[a.principal() == Principal.USER ? 0 : 1].add(a.principalName());
        }
        List<ObjectRolesRepresentation.Entry> entries = new ArrayList<>();
        byRole.forEach((role, holders) -> entries.add(new ObjectRolesRepresentation.Entry(role, holders[0], holders[1])));
        return new ObjectRolesRepresentation(entries);
    }

    public NestedRoleRepresentation add(Model model, UUID objectId, NestedRoleRepresentation request) {
        Resolved resolved = resolve(model, request);
        for (UserModel u : resolved.users) {
            if (assigned(Principal.USER, u.id(), resolved.role, model, objectId)) {
                throw ApiException.nonField("El rol ya está asignado al usuario '" + u.username() + "'.");
            }
        }
        for (GroupModel g : resolved.groups) {
            if (assigned(Principal.GROUP, g.id(), resolved.role, model, objectId)) {
                throw ApiException.nonField("El rol ya está asignado al grupo '" + g.name() + "'.");
            }
        }
        resolved.users.forEach(u -> assignments.addAssignment(Principal.USER, Ids.newId(), u.id(), resolved.role.id(), null,
                model.label(), objectId.toString()));
        resolved.groups.forEach(g -> assignments.addAssignment(Principal.GROUP, Ids.newId(), g.id(), resolved.role.id(), null,
                model.label(), objectId.toString()));
        rbac.forget();
        iamAudit.record("role.assigned", model.label(), objectId, Map.of("role", resolved.role.name(),
                "users", request.usersOrEmpty(), "groups", request.groupsOrEmpty()));
        return new NestedRoleRepresentation(request.role(), request.usersOrEmpty(), request.groupsOrEmpty());
    }

    public NestedRoleRepresentation remove(Model model, UUID objectId, NestedRoleRepresentation request) {
        Resolved resolved = resolve(model, request);
        for (UserModel u : resolved.users) {
            if (!assigned(Principal.USER, u.id(), resolved.role, model, objectId)) {
                throw ApiException.nonField("El rol no está asignado al usuario '" + u.username() + "'.");
            }
        }
        for (GroupModel g : resolved.groups) {
            if (!assigned(Principal.GROUP, g.id(), resolved.role, model, objectId)) {
                throw ApiException.nonField("El rol no está asignado al grupo '" + g.name() + "'.");
            }
        }
        resolved.users.forEach(u -> assignments.deleteObjectAssignment(Principal.USER, u.id(), resolved.role.id(), model.label(),
                objectId.toString()));
        resolved.groups.forEach(g -> assignments.deleteObjectAssignment(Principal.GROUP, g.id(), resolved.role.id(), model.label(),
                objectId.toString()));
        rbac.forget();
        iamAudit.record("role.removed", model.label(), objectId, Map.of("role", resolved.role.name(),
                "users", request.usersOrEmpty(), "groups", request.groupsOrEmpty()));
        return new NestedRoleRepresentation(request.role(), request.usersOrEmpty(), request.groupsOrEmpty());
    }

    private record Resolved(RoleModel role, List<UserModel> users, List<GroupModel> groups) {}

    private Resolved resolve(Model model, NestedRoleRepresentation request) {
        if (request == null || request.role() == null || request.role().isBlank()) {
            throw ApiException.field("role", "Este campo es obligatorio.");
        }
        if (request.usersOrEmpty().isEmpty() && request.groupsOrEmpty().isEmpty()) {
            throw ApiException.nonField("Indique al menos un usuario o un grupo.");
        }
        RoleModel role = roles.getRoleByName(request.role())
                .orElseThrow(() -> ApiException.field("role", "No existe el rol " + request.role() + "."));
        boolean fits = role.permissions().stream().map(Permission::byCodename).flatMap(Optional::stream)
                .anyMatch(p -> p.model() == model);
        if (!fits) {
            throw ApiException.field("role", "El rol " + role.name() + " no tiene ningún permiso sobre este tipo de objeto.");
        }
        List<UserModel> found = new ArrayList<>();
        for (String username : request.usersOrEmpty()) {
            found.add(users.getUserByUsername(username)
                    .orElseThrow(() -> ApiException.field("users", "No existe el usuario '" + username + "'.")));
        }
        List<GroupModel> foundGroups = new ArrayList<>();
        for (String name : request.groupsOrEmpty()) {
            foundGroups.add(groups.getGroupByName(name)
                    .orElseThrow(() -> ApiException.field("groups", "No existe el grupo '" + name + "'.")));
        }
        return new Resolved(role, found, foundGroups);
    }

    private boolean assigned(Principal principal, UUID principalId, RoleModel role, Model model, UUID objectId) {
        String name = principal == Principal.USER
                ? users.getUser(principalId).map(UserModel::username).orElse(null)
                : groups.getGroup(principalId).map(GroupModel::name).orElse(null);
        return assignments.getObjectRoles(model.label(), objectId.toString()).stream()
                .anyMatch(a -> a.role().equals(role.name()) && a.principal() == principal && a.principalName().equals(name));
    }
}
