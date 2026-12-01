package io.github.projectopenubl.xhandler.managers;

import io.github.projectopenubl.xhandler.models.RoleModel;
import io.github.projectopenubl.xhandler.models.RoleProvider;
import io.github.projectopenubl.xhandler.representations.idm.RoleRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.RoleRequestRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.RoleUpdateRepresentation;
import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import io.github.projectopenubl.xhandler.security.Permission;
import io.github.projectopenubl.xhandler.utils.Ids;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.Map;

/**
 * Roles: named sets of permissions (DESIGN.md §6). Locked roles are built in ({@link PermissionSync})
 * and can't be changed or deleted; deleting a custom role removes its assignments, as in pulpcore.
 * Every method joins the caller's transaction.
 */
@ApplicationScoped
@Transactional(Transactional.TxType.MANDATORY)
public class RoleManager {

    private final RoleProvider roles;
    private final IamAudit audit;

    public RoleManager(RoleProvider roles, IamAudit audit) {
        this.roles = roles;
        this.audit = audit;
    }

    public RoleModel getRole(UUID id) {
        return roles.getRole(id).orElseThrow(ApiException::notFound);
    }

    /** The role named {@code name}, or 422. */
    public RoleModel getRoleByName(String name) {
        return roles.getRoleByName(name == null ? "" : name.strip())
                .orElseThrow(() -> ApiException.invalid("unknown_role", "No existe el rol " + name + ".", null));
    }

    public RoleModel create(RoleRequestRepresentation request) {
        String name = checkName(request.name());
        Set<String> permissions = checkPermissions(request.permissions());
        UUID id = Ids.newId();
        if (!roles.addRole(id, name, description(request.description()), false)) {
            throw nameTaken();
        }
        roles.setRolePermissions(id, permissions);
        audit.record("role.created", "role", id, Map.of("name", name, "permissions", permissions));
        return getRole(id);
    }

    public RoleModel update(UUID id, RoleUpdateRepresentation request) {
        RoleModel role = unlocked(id);
        String name = request.name() == null ? role.name() : checkName(request.name());
        String description = request.description() == null ? role.description() : description(request.description());
        if ((!name.equals(role.name()) || !java.util.Objects.equals(description, role.description()))
                && !roles.updateRole(id, name, description)) {
            throw nameTaken();
        }
        if (request.permissions() != null) {
            Set<String> permissions = checkPermissions(request.permissions());
            if (!permissions.equals(new TreeSet<>(role.permissions()))) {
                roles.setRolePermissions(id, permissions);
            }
        }
        RoleModel updated = getRole(id);
        audit.record("role.updated", "role", id, Map.of("name", updated.name(), "permissions", updated.permissions()));
        return updated;
    }

    public void delete(UUID id) {
        RoleModel role = unlocked(id);
        roles.deleteRole(id);
        audit.record("role.deleted", "role", id, Map.of("name", role.name()));
    }

    private RoleModel unlocked(UUID id) {
        RoleModel role = getRole(id);
        if (role.locked()) {
            throw new ApiException(403, "role_locked", "El rol está bloqueado.");
        }
        return role;
    }

    private static String checkName(String name) {
        String stripped = name == null ? "" : name.strip();
        if (stripped.isEmpty() || stripped.length() > 128) {
            throw ApiException.invalid("invalid_request", "El nombre del rol debe tener entre 1 y 128 caracteres.", "name");
        }
        if (stripped.startsWith(Permission.PREFIX)) {
            throw ApiException.invalid("invalid_request", "El prefijo xhandler. está reservado para los roles incorporados.", "name");
        }
        return stripped;
    }

    private static String description(String description) {
        return description == null || description.isBlank() ? null : description.strip();
    }

    /** The codenames, or 422 naming the first that isn't in the catalog. */
    static Set<String> checkPermissions(List<String> codenames) {
        Set<String> permissions = new TreeSet<>();
        for (String codename : codenames) {
            if (codename == null || Permission.byCodename(codename).isEmpty()) {
                throw ApiException.invalid("unknown_permission", "Permiso desconocido: " + codename + ".", codename);
            }
            permissions.add(codename);
        }
        return permissions;
    }

    private static ApiException nameTaken() {
        return ApiException.field("name", "Ya existe un rol con ese nombre.");
    }

    public static RoleRepresentation toRepresentation(RoleModel r) {
        return new RoleRepresentation(io.github.projectopenubl.xhandler.resources.ApiPaths.roleHref(r.id()),
                io.github.projectopenubl.xhandler.utils.Prn.role(r.id()), r.id(), r.name(), r.description(), r.permissions(), r.locked(), r.createdAt(), r.updatedAt());
    }
}
