package io.github.projectopenubl.xhandler.managers;

import io.github.projectopenubl.xhandler.models.GroupModel;
import io.github.projectopenubl.xhandler.models.GroupProvider;
import io.github.projectopenubl.xhandler.models.MembershipProvider;
import io.github.projectopenubl.xhandler.models.RoleAssignmentModel;
import io.github.projectopenubl.xhandler.models.RoleAssignmentProvider;
import io.github.projectopenubl.xhandler.models.RoleAssignmentProvider.Principal;
import io.github.projectopenubl.xhandler.models.RoleModel;
import io.github.projectopenubl.xhandler.models.RoleProvider;
import io.github.projectopenubl.xhandler.models.UserProvider;
import io.github.projectopenubl.xhandler.representations.idm.RoleAssignmentRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.RoleAssignmentRequestRepresentation;
import io.github.projectopenubl.xhandler.resources.ApiPaths;
import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import io.github.projectopenubl.xhandler.security.CurrentActor;
import io.github.projectopenubl.xhandler.security.DomainsConfig;
import io.github.projectopenubl.xhandler.security.Permission;
import io.github.projectopenubl.xhandler.security.Permission.Model;
import io.github.projectopenubl.xhandler.security.Rbac;
import io.github.projectopenubl.xhandler.utils.Ids;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Role assignments to users and groups (pulpcore's UserRole/GroupRole, role_util.assign_role): a
 * role given globally, on a domain (its permissions on the objects inside it) or on one object.
 * pulp's validation applies: an object and a domain are mutually exclusive, a role on an object must
 * carry a permission on that object's model, a role on a domain a permission on a model whose
 * objects live in domains, and an assignment exists once. The endpoints are superuser-only (their
 * access policy), as pulp's.
 */
@ApplicationScoped
@Transactional(Transactional.TxType.MANDATORY)
public class RoleAssignmentManager {

    private static final Pattern PRN = Pattern.compile("prn:xhandler\\.(\\w+):([0-9a-fA-F-]{36})");
    private static final Pattern DOMAIN_HREF = Pattern.compile(".*/api/v1/domains/([0-9a-fA-F-]{36})/?");
    private static final Pattern OBJECT_HREF = Pattern.compile(".*/api/v1/(companies|tasks|groups)/([0-9a-fA-F-]{36})/?");

    private final RoleAssignmentProvider assignments;
    private final RoleProvider roles;
    private final UserProvider users;
    private final GroupProvider groups;
    private final MembershipProvider membership;
    private final CurrentActor currentActor;
    private final Rbac rbac;
    private final IamAudit iamAudit;

    public RoleAssignmentManager(RoleAssignmentProvider assignments, RoleProvider roles, UserProvider users, GroupProvider groups,
            MembershipProvider membership, CurrentActor currentActor, Rbac rbac, IamAudit iamAudit) {
        this.assignments = assignments;
        this.roles = roles;
        this.users = users;
        this.groups = groups;
        this.membership = membership;
        this.currentActor = currentActor;
        this.rbac = rbac;
        this.iamAudit = iamAudit;
    }

    /** pulp's role assignment filters: role lookups, content_object and domain (an href, or {@code "null"}). */
    public record Filter(String role, List<String> roleIn, String roleContains, String roleIcontains, String roleStartswith,
            String contentObject, String domain, String ordering, List<UUID> ids) {}

    public List<RoleAssignmentRepresentation> list(Principal principal, UUID principalId, Filter filter) {
        requirePrincipal(principal, principalId);
        Predicate<RoleAssignmentModel> keep = a -> true;
        if (filter.role() != null) {
            keep = keep.and(a -> a.roleName().equals(filter.role()));
        }
        if (filter.roleIn() != null && !filter.roleIn().isEmpty()) {
            keep = keep.and(a -> filter.roleIn().contains(a.roleName()));
        }
        if (filter.roleContains() != null) {
            keep = keep.and(a -> a.roleName().contains(filter.roleContains()));
        }
        if (filter.roleIcontains() != null) {
            String fragment = filter.roleIcontains().toLowerCase(java.util.Locale.ROOT);
            keep = keep.and(a -> a.roleName().toLowerCase(java.util.Locale.ROOT).contains(fragment));
        }
        if (filter.roleStartswith() != null) {
            keep = keep.and(a -> a.roleName().startsWith(filter.roleStartswith()));
        }
        if (filter.contentObject() != null) {
            if ("null".equals(filter.contentObject())) {
                keep = keep.and(a -> a.objectId() == null);
            } else {
                ObjectRef object = resolveObject(filter.contentObject(), null);
                keep = keep.and(a -> object.model().label().equals(a.contentType()) && object.id().toString().equals(a.objectId()));
            }
        }
        if (filter.ids() != null) {
            // pulp's pulp_id__in
            keep = keep.and(a -> filter.ids().contains(a.id()));
        }
        if (filter.domain() != null) {
            if ("null".equals(filter.domain())) {
                keep = keep.and(a -> a.domainId() == null);
            } else {
                UUID domainId = resolveDomain(filter.domain());
                keep = keep.and(a -> domainId.equals(a.domainId()));
            }
        }
        Comparator<RoleAssignmentModel> order = switch (filter.ordering() == null ? "" : filter.ordering()) {
            case "role" -> Comparator.comparing(RoleAssignmentModel::roleName);
            case "-role" -> Comparator.comparing(RoleAssignmentModel::roleName).reversed();
            case "description" -> Comparator.comparing(a -> a.roleDescription() == null ? "" : a.roleDescription());
            case "-description" -> Comparator.<RoleAssignmentModel, String>comparing(a -> a.roleDescription() == null ? "" : a.roleDescription()).reversed();
            case "" -> Comparator.comparing(RoleAssignmentModel::createdAt).reversed();
            default -> throw ApiException.field("ordering", "Orden desconocido: " + filter.ordering() + ".");
        };
        return toRepresentations(principal, assignments.getAssignments(principal, principalId).stream().filter(keep).sorted(order).toList());
    }

    public RoleAssignmentRepresentation get(Principal principal, UUID principalId, UUID assignmentId) {
        requirePrincipal(principal, principalId);
        return toRepresentations(principal, List.of(assignments.getAssignment(principal, principalId, assignmentId)
                .orElseThrow(ApiException::notFound))).getFirst();
    }

    public RoleAssignmentRepresentation assign(Principal principal, UUID principalId, RoleAssignmentRequestRepresentation request) {
        requirePrincipal(principal, principalId);
        RoleModel role = roles.getRoleByName(request.role())
                .orElseThrow(() -> ApiException.field("role", "No existe el rol " + request.role() + "."));
        String objectRef = request.contentObject() != null ? request.contentObject() : request.contentObjectPrn();
        if (objectRef != null && request.domain() != null) {
            throw ApiException.nonField("El dominio y el objeto son excluyentes.");
        }
        ObjectRef object = objectRef == null ? null : resolveObject(objectRef, request.contentObject() != null ? "content_object" : "content_object_prn");
        UUID domainId = request.domain() == null ? null : resolveDomain(request.domain());
        List<Permission> permissions = role.permissions().stream().map(Permission::byCodename).flatMap(Optional::stream).toList();
        if (object != null && permissions.stream().noneMatch(p -> p.model() == object.model())) {
            throw ApiException.nonField("El rol " + role.name() + " no tiene ningún permiso sobre ese tipo de objeto.");
        }
        if (domainId != null && permissions.stream().noneMatch(p -> p.model().domainScoped())) {
            throw ApiException.nonField("El rol " + role.name() + " no tiene ningún permiso sobre objetos que vivan en un dominio.");
        }
        UUID id = Ids.newId();
        if (!assignments.addAssignment(principal, id, principalId, role.id(), domainId,
                object == null ? null : object.model().label(), object == null ? null : object.id().toString())) {
            throw ApiException.nonField(principal == Principal.USER ? "El rol ya está asignado a este usuario." : "El rol ya está asignado a este grupo.");
        }
        rbac.forget();
        iamAudit.record("role.assigned", principal == Principal.USER ? "user" : "group", principalId, Map.of("role", role.name()));
        return get(principal, principalId, id);
    }

    public void unassign(Principal principal, UUID principalId, UUID assignmentId) {
        requirePrincipal(principal, principalId);
        RoleAssignmentModel assignment = assignments.getAssignment(principal, principalId, assignmentId).orElseThrow(ApiException::notFound);
        assignments.deleteAssignment(principal, assignmentId);
        rbac.forget();
        iamAudit.record("role.removed", principal == Principal.USER ? "user" : "group", principalId, Map.of("role", assignment.roleName()));
    }

    // Creation hooks (pulp's add_roles_for_object_creator / users / groups)

    public void assignToCaller(String roleName, Model model, Object objectId) {
        UUID userId = currentActor.isAuthenticated() ? currentActor.get().userId() : null;
        if (userId != null) {
            hook(Principal.USER, userId, roleName, model, objectId);
        }
    }

    public void assignToUser(String username, String roleName, Model model, Object objectId) {
        users.getUserByUsername(username).ifPresent(u -> hook(Principal.USER, u.id(), roleName, model, objectId));
    }

    public void assignToGroup(String groupName, String roleName, Model model, Object objectId) {
        groups.getGroupByName(groupName).map(GroupModel::id).ifPresent(g -> hook(Principal.GROUP, g, roleName, model, objectId));
    }

    private void hook(Principal principal, UUID principalId, String roleName, Model model, Object objectId) {
        RoleModel role = roles.getRoleByName(roleName).orElseThrow(() -> new IllegalStateException("no role " + roleName));
        assignments.addAssignment(principal, Ids.newId(), principalId, role.id(), null, model.label(), objectId.toString());
        rbac.forget();
    }

    // Objects and domains named by href or PRN

    record ObjectRef(Model model, UUID id) {}

    private ObjectRef resolveObject(String ref, String field) {
        String name = field == null ? "content_object" : field;
        Matcher prn = PRN.matcher(ref);
        ObjectRef object = null;
        if (prn.matches()) {
            object = Model.byLabel(prn.group(1)).map(m -> new ObjectRef(m, UUID.fromString(prn.group(2)))).orElse(null);
        } else {
            Matcher domain = DOMAIN_HREF.matcher(ref);
            Matcher href = OBJECT_HREF.matcher(ref);
            if (domain.matches()) {
                UUID domainId = UUID.fromString(domain.group(1));
                object = membership.getDomainName(domainId).map(n -> new ObjectRef(Model.DOMAIN, domainId)).orElse(null);
            } else if (href.matches()) {
                Model model = switch (href.group(1)) {
                    case "companies" -> Model.COMPANY;
                    case "tasks" -> Model.TASK;
                    default -> Model.GROUP;
                };
                object = new ObjectRef(model, UUID.fromString(href.group(2)));
            }
        }
        if (object == null || !exists(object)) {
            throw ApiException.field(name, "No existe el objeto " + ref + ".");
        }
        return object;
    }

    private boolean exists(ObjectRef object) {
        return switch (object.model()) {
            case GROUP -> groups.getGroup(object.id()).isPresent();
            case USER -> users.getUser(object.id()).isPresent();
            case ROLE -> roles.getRole(object.id()).isPresent();
            default -> assignments.getObjectDomainName(object.model().label(), object.id()).isPresent();
        };
    }

    private UUID resolveDomain(String ref) {
        Matcher prn = PRN.matcher(ref);
        if (prn.matches() && "domain".equals(prn.group(1))) {
            UUID id = UUID.fromString(prn.group(2));
            if (assignments.getObjectDomainName("domain", id).isPresent()) {
                return id;
            }
        } else {
            Matcher href = DOMAIN_HREF.matcher(ref);
            if (href.matches()) {
                UUID id = UUID.fromString(href.group(1));
                if (membership.getDomainName(id).isPresent()) {
                    return id;
                }
            }
        }
        throw ApiException.field("domain", "No existe el dominio " + ref + ".");
    }

    private void requirePrincipal(Principal principal, UUID principalId) {
        boolean exists = principal == Principal.USER ? users.getUser(principalId).isPresent() : groups.getGroup(principalId).isPresent();
        if (!exists) {
            throw ApiException.notFound();
        }
    }

    private List<RoleAssignmentRepresentation> toRepresentations(Principal principal, List<RoleAssignmentModel> page) {
        Map<UUID, List<String>> permissions = new HashMap<>();
        return page.stream().map(a -> {
            String objectHref = null;
            String objectPrn = null;
            if (a.objectId() != null) {
                Model model = Model.byLabel(a.contentType()).orElse(null);
                objectPrn = "prn:xhandler." + a.contentType() + ":" + a.objectId();
                if (model != null) {
                    objectHref = href(model, UUID.fromString(a.objectId()));
                }
            }
            String owner = principal == Principal.USER ? "users" : "groups";
            return new RoleAssignmentRepresentation(
                    ApiPaths.domainApi(DomainsConfig.DEFAULT) + owner + "/" + a.principalId() + "/roles/" + a.id() + "/",
                    "prn:xhandler." + (principal == Principal.USER ? "userrole" : "grouprole") + ":" + a.id(),
                    a.createdAt(), a.roleName(), objectHref, objectPrn,
                    a.domainId() == null ? null : ApiPaths.domainHref(a.domainId()),
                    a.roleDescription(),
                    permissions.computeIfAbsent(a.roleId(), id -> roles.getRole(id).map(RoleModel::permissions).orElse(List.of())));
        }).toList();
    }

    /** An object's href; the domain-scoped ones under their domain's path. */
    private String href(Model model, UUID id) {
        return switch (model) {
            case DOMAIN -> assignments.getObjectDomainName("domain", id).map(n -> ApiPaths.domainHref(id)).orElse(null);
            case GROUP -> ApiPaths.domainApi(DomainsConfig.DEFAULT) + "groups/" + id + "/";
            case USER -> ApiPaths.domainApi(DomainsConfig.DEFAULT) + "users/" + id + "/";
            case ROLE -> ApiPaths.domainApi(DomainsConfig.DEFAULT) + "roles/" + id + "/";
            case COMPANY -> assignments.getObjectDomainName("company", id).map(d -> ApiPaths.companyHref(d, id)).orElse(null);
            case TASK -> assignments.getObjectDomainName("task", id).map(d -> ApiPaths.taskHref(d, id)).orElse(null);
            default -> null;
        };
    }
}
