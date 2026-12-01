package io.github.projectopenubl.xhandler.managers;

import io.github.projectopenubl.xhandler.models.DomainProvider;
import io.github.projectopenubl.xhandler.models.GroupModel;
import io.github.projectopenubl.xhandler.models.GroupProvider;
import io.github.projectopenubl.xhandler.models.MembershipProvider;
import io.github.projectopenubl.xhandler.models.RoleAssignmentModel;
import io.github.projectopenubl.xhandler.models.RoleAssignmentProvider;
import io.github.projectopenubl.xhandler.models.RoleAssignmentProvider.DomainAssignment;
import io.github.projectopenubl.xhandler.models.RoleAssignmentProvider.Principal;
import io.github.projectopenubl.xhandler.models.RoleModel;
import io.github.projectopenubl.xhandler.models.RoleProvider;
import io.github.projectopenubl.xhandler.models.UserModel;
import io.github.projectopenubl.xhandler.models.UserProvider;
import io.github.projectopenubl.xhandler.representations.idm.DomainRoleRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.DomainRoleRequestRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.GroupRefRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.GroupUserRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.PrincipalsRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.RoleAssignmentRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.UserRefRepresentation;
import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import io.github.projectopenubl.xhandler.security.Actor;
import io.github.projectopenubl.xhandler.security.CurrentActor;
import io.github.projectopenubl.xhandler.security.DomainAccess;
import io.github.projectopenubl.xhandler.security.DomainScope;
import io.github.projectopenubl.xhandler.security.IamAccess;
import io.github.projectopenubl.xhandler.security.LockedRole;
import io.github.projectopenubl.xhandler.security.Permission;
import io.github.projectopenubl.xhandler.utils.Ids;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Role assignments to users and groups, on one domain or globally (pulpcore's UserRole and
 * GroupRole, DESIGN.md §6), with the guards:
 *
 * <ul>
 *   <li>who may assign: the global {@code manage_roles_user}/{@code manage_roles_group} (or a
 *       platform administrator), or {@code manage_roles_domain} on the assignment's domain;
 *   <li>no escalation: the caller must hold every permission of the role where it is assigned (on
 *       the domain, or globally), platform administrators aside;
 *   <li>a domain keeps at least one user assigned {@code xhandler.domain_owner} directly: changes
 *       of a domain's assignments lock its row, so two owners removing each other can't both succeed.
 * </ul>
 *
 * Assignment changes on a domain go to its audit log ({@code role.assigned}, {@code role.removed}).
 * Every method joins the caller's transaction.
 */
@ApplicationScoped
@Transactional(Transactional.TxType.MANDATORY)
public class RoleAssignmentManager {

    private final RoleAssignmentProvider assignments;
    private final RoleProvider roles;
    private final RoleManager roleManager;
    private final UserProvider users;
    private final UserManager userManager;
    private final GroupProvider groups;
    private final MembershipProvider membership;
    private final DomainProvider domainProvider;
    private final DomainAccess access;
    private final IamAccess iam;
    private final CurrentActor currentActor;
    private final AuditManager auditor;
    private final IamAudit iamAudit;

    public RoleAssignmentManager(RoleAssignmentProvider assignments, RoleProvider roles, RoleManager roleManager, UserProvider users,
            UserManager userManager, GroupProvider groups, MembershipProvider membership, DomainProvider domainProvider,
            DomainAccess access, IamAccess iam, CurrentActor currentActor, AuditManager auditor, IamAudit iamAudit) {
        this.assignments = assignments;
        this.roles = roles;
        this.roleManager = roleManager;
        this.users = users;
        this.userManager = userManager;
        this.groups = groups;
        this.membership = membership;
        this.domainProvider = domainProvider;
        this.access = access;
        this.iam = iam;
        this.currentActor = currentActor;
        this.auditor = auditor;
        this.iamAudit = iamAudit;
    }

    // Assignments of one user or group (/users/{id}/roles, /groups/{id}/roles)

    /** How many assignments {@link #list} pages over (after its checks). */
    public long count(Principal principal, UUID principalId, String role, String domain) {
        return assignments.countAssignments(principal, principalId, role, domain);
    }

    public List<RoleAssignmentRepresentation> list(Principal principal, UUID principalId, String role, String domain, int offset, int limit) {
        iam.require(managePermission(principal));
        requirePrincipal(principal, principalId);
        return toRepresentations(assignments.getAssignments(principal, principalId, role, domain, offset, limit));
    }

    public RoleAssignmentRepresentation assign(Principal principal, UUID principalId, String roleName, String domainName) {
        requirePrincipal(principal, principalId);
        RoleModel role = roleManager.getRoleByName(roleName);
        UUID domainId = domainName == null ? null : access.idOf(domainName);
        Change change = authorize(principal, domainId);
        guardEscalation(change, role);
        UUID id = Ids.newId();
        if (!assignments.addAssignment(principal, id, principalId, role.id(), domainId)) {
            throw ApiException.conflict("role_assigned", "El rol ya está asignado.");
        }
        audit(change, "role.assigned", principal, principalId, role);
        return toRepresentations(List.of(assignments.getAssignment(principal, principalId, id).orElseThrow())).getFirst();
    }

    public void unassign(Principal principal, UUID principalId, UUID assignmentId) {
        requirePrincipal(principal, principalId);
        RoleAssignmentModel assignment = assignments.getAssignment(principal, principalId, assignmentId).orElse(null);
        if (assignment == null) {
            // Callers without the global permission don't learn which assignments exist
            iam.require(managePermission(principal));
            throw ApiException.notFound();
        }
        Change change = authorize(principal, assignment.domainId());
        RoleModel role = roleManager.getRole(assignment.roleId());
        guardEscalation(change, role);
        keepAnOwner(change, principal, role);
        assignments.deleteAssignment(principal, assignmentId);
        audit(change, "role.removed", principal, principalId, role);
    }

    // Roles on one domain (pulpcore's RolesMixin: list_roles, add_role, remove_role)

    public List<DomainRoleRepresentation> listDomainRoles(DomainScope scope) {
        Map<String, DomainRoleRepresentation> byRole = new LinkedHashMap<>();
        for (DomainAssignment a : assignments.getDomainAssignments(scope.domainId())) {
            DomainRoleRepresentation entry = byRole.computeIfAbsent(a.roleName(),
                    name -> new DomainRoleRepresentation(name, a.roleDescription(), new ArrayList<>(), new ArrayList<>()));
            if (a.principal() == Principal.USER) {
                entry.users().add(new UserRefRepresentation(a.principalId(), a.principalName()));
            } else {
                entry.groups().add(new GroupRefRepresentation(a.principalId(), a.principalName()));
            }
        }
        return List.copyOf(byRole.values());
    }

    /** Gives the role on the domain to the users and groups named; those that have it already are left as they are. */
    public DomainRoleRepresentation addDomainRole(DomainScope scope, DomainRoleRequestRepresentation request) {
        RoleModel role = roleManager.getRoleByName(request.role());
        Change change = lock(scope);
        guardEscalation(change, role);
        for (UserModel user : namedUsers(request)) {
            if (assignments.addAssignment(Principal.USER, Ids.newId(), user.id(), role.id(), scope.domainId())) {
                audit(change, "role.assigned", Principal.USER, user.id(), role);
            }
        }
        for (GroupModel group : namedGroups(request)) {
            if (assignments.addAssignment(Principal.GROUP, Ids.newId(), group.id(), role.id(), scope.domainId())) {
                audit(change, "role.assigned", Principal.GROUP, group.id(), role);
            }
        }
        return domainRole(scope, role);
    }

    /** Takes the role on the domain from the users and groups named; those without it are left as they are. */
    public DomainRoleRepresentation removeDomainRole(DomainScope scope, DomainRoleRequestRepresentation request) {
        RoleModel role = roleManager.getRoleByName(request.role());
        Change change = lock(scope);
        guardEscalation(change, role);
        for (UserModel user : namedUsers(request)) {
            RoleAssignmentModel assignment = assignments.findAssignment(Principal.USER, user.id(), role.id(), scope.domainId()).orElse(null);
            if (assignment != null) {
                keepAnOwner(change, Principal.USER, role);
                assignments.deleteAssignment(Principal.USER, assignment.id());
                audit(change, "role.removed", Principal.USER, user.id(), role);
            }
        }
        for (GroupModel group : namedGroups(request)) {
            RoleAssignmentModel assignment = assignments.findAssignment(Principal.GROUP, group.id(), role.id(), scope.domainId()).orElse(null);
            if (assignment != null) {
                assignments.deleteAssignment(Principal.GROUP, assignment.id());
                audit(change, "role.removed", Principal.GROUP, group.id(), role);
            }
        }
        return domainRole(scope, role);
    }

    /**
     * Users (by username or email) and groups (by name) matching {@code q} exactly, so that domain
     * administrators find whom to give a role without browsing the platform's users.
     */
    public PrincipalsRepresentation findPrincipals(String q) {
        String query = q == null ? "" : q.strip();
        if (query.isEmpty()) {
            return new PrincipalsRepresentation(List.of(), List.of());
        }
        return new PrincipalsRepresentation(
                users.getUsersExact(query).stream()
                        .map(u -> new GroupUserRepresentation(u.id(), u.username(), u.email())).toList(),
                groups.getGroupByName(query).stream().map(g -> new GroupRefRepresentation(g.id(), g.name())).toList());
    }

    /** The user's creator assignment of a new domain (pulpcore's creation hook): they become its owner. */
    public void assignOwner(DomainScope scope, UUID userId) {
        RoleModel owner = roles.getRoleByName(LockedRole.DOMAIN_OWNER.roleName()).orElseThrow();
        assignments.addAssignment(Principal.USER, Ids.newId(), userId, owner.id(), scope.domainId());
        auditor.record(scope, "role.assigned", "user", userId, Map.of("role", owner.name()));
    }

    // Guards

    /** Who changes what: the domain (null when global), the caller and their permissions there. */
    private record Change(UUID domainId, Actor actor, Set<String> permissions, boolean exempt) {}

    private Change authorize(Principal principal, UUID domainId) {
        Actor actor = currentActor.get();
        boolean exempt = iam.isPlatformAdmin();
        if (domainId == null) {
            iam.require(managePermission(principal));
            return new Change(null, actor, iam.globalPermissions(), exempt);
        }
        if (!iam.has(managePermission(principal))) {
            access.enter(domainId, Permission.MANAGE_ROLES_DOMAIN);
        }
        return lock(new DomainScope(domainId, actor, Set.of()), exempt);
    }

    private Change lock(DomainScope scope) {
        return lock(scope, iam.isPlatformAdmin());
    }

    /** Locks the domain row: a domain's assignment changes run one at a time (the owner count stays true). */
    private Change lock(DomainScope scope, boolean exempt) {
        access.setDomain(scope.domainId());
        domainProvider.getDomainForUpdate(scope.domainId()).orElseThrow(ApiException::notFound);
        Actor actor = scope.actor();
        Set<String> permissions = actor.userId() == null ? Set.of() : Set.copyOf(membership.getDomainPermissions(scope.domainId(), actor.userId()));
        return new Change(scope.domainId(), actor, permissions, exempt);
    }

    private static void guardEscalation(Change change, RoleModel role) {
        if (!change.exempt() && !change.permissions().containsAll(role.permissions())) {
            throw new ApiException(403, "permission_escalation",
                    "No puede asignar ni quitar un rol con permisos que usted no tiene" + (change.domainId() == null ? "." : " en el dominio."));
        }
    }

    private void keepAnOwner(Change change, Principal principal, RoleModel role) {
        if (change.domainId() != null && principal == Principal.USER && LockedRole.DOMAIN_OWNER.roleName().equals(role.name())
                && assignments.countUserAssignments(role.id(), change.domainId()) <= 1) {
            throw ApiException.conflict("last_owner", "El dominio debe conservar al menos un propietario.");
        }
    }

    private void audit(Change change, String action, Principal principal, UUID principalId, RoleModel role) {
        if (change.domainId() == null) {
            iamAudit.record(action, principal == Principal.USER ? "user" : "group", principalId, Map.of("role", role.name()));
            return;
        }
        auditor.record(new DomainScope(change.domainId(), change.actor(), Set.of()), action,
                principal == Principal.USER ? "user" : "group", principalId, Map.of("role", role.name()));
    }

    private static Permission managePermission(Principal principal) {
        return principal == Principal.USER ? Permission.MANAGE_ROLES_USER : Permission.MANAGE_ROLES_GROUP;
    }

    private void requirePrincipal(Principal principal, UUID principalId) {
        boolean exists = principal == Principal.USER ? users.getUser(principalId).isPresent() : groups.getGroup(principalId).isPresent();
        if (!exists) {
            throw ApiException.notFound();
        }
    }

    private List<UserModel> namedUsers(DomainRoleRequestRepresentation request) {
        return request.users() == null ? List.of() : request.users().stream().map(userManager::getUserByUsername).toList();
    }

    private List<GroupModel> namedGroups(DomainRoleRequestRepresentation request) {
        if (request.groups() == null) {
            return List.of();
        }
        return request.groups().stream()
                .map(name -> groups.getGroupByName(name == null ? "" : name.strip())
                        .orElseThrow(() -> ApiException.invalid("unknown_group", "No existe el grupo " + name + ".", null)))
                .toList();
    }

    private DomainRoleRepresentation domainRole(DomainScope scope, RoleModel role) {
        return listDomainRoles(scope).stream().filter(r -> r.role().equals(role.name())).findFirst()
                .orElse(new DomainRoleRepresentation(role.name(), role.description(), List.of(), List.of()));
    }

    private List<RoleAssignmentRepresentation> toRepresentations(List<RoleAssignmentModel> page) {
        Map<UUID, List<String>> permissions = new HashMap<>();
        return page.stream().map(a -> new RoleAssignmentRepresentation(a.id(), a.roleName(), a.roleDescription(),
                permissions.computeIfAbsent(a.roleId(), id -> roles.getRole(id).map(RoleModel::permissions).orElse(List.of())),
                a.domainName(), a.createdAt())).toList();
    }
}
