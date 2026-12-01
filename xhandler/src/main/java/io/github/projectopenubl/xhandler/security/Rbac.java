package io.github.projectopenubl.xhandler.security;

import io.github.projectopenubl.xhandler.models.RoleAssignmentProvider;
import io.github.projectopenubl.xhandler.models.RoleAssignmentProvider.Grant;
import io.github.projectopenubl.xhandler.security.Permission.Model;
import io.quarkus.arc.Arc;
import io.quarkus.arc.ManagedContext;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.context.RequestScoped;
import io.quarkus.narayana.jta.QuarkusTransaction;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * pulpcore's {@code ObjectRolePermissionBackend} and the access conditions built on it
 * (pulpcore/backends.py, global_access_conditions.py). A permission is granted by:
 * <ul>
 *   <li>a <b>global</b> assignment (no domain, no object): on the whole model ({@code has_model_perms});</li>
 *   <li>a <b>domain-level</b> assignment: on the objects inside that domain — so never a permission
 *       about the domain itself, or about users, groups and roles ({@code has_domain_perms});</li>
 *   <li>an <b>object-level</b> assignment: on that one object, when the permission is about its model
 *       ({@code has_obj_perms}).</li>
 * </ul>
 * The superuser (the Keycloak realm role {@code platform-admin}) holds every permission.
 */
@ApplicationScoped
public class Rbac {

    /**
     * The caller's grants, read once per request. Reached through methods: a field read on the
     * injected client proxy would bypass the request scope.
     */
    @RequestScoped
    public static class Grants {
        private List<Grant> loaded;

        public List<Grant> get() {
            return loaded;
        }

        public void set(List<Grant> grants) {
            this.loaded = grants;
        }
    }

    private final CurrentActor currentActor;
    private final RoleAssignmentProvider assignments;
    private final Grants grants;
    private final DomainsConfig domains;

    public Rbac(CurrentActor currentActor, RoleAssignmentProvider assignments, Grants grants, DomainsConfig domains) {
        this.currentActor = currentActor;
        this.assignments = assignments;
        this.grants = grants;
        this.domains = domains;
    }

    public boolean isSuperuser() {
        return currentActor.isPlatformAdmin();
    }

    List<Grant> grants() {
        ManagedContext request = Arc.container().requestContext();
        UUID userId = currentActor.get().userId();
        if (userId == null) {
            return List.of();
        }
        if (!request.isActive()) {
            return load(userId);
        }
        if (grants.get() == null) {
            grants.set(load(userId));
        }
        return grants.get();
    }

    private List<Grant> load(UUID userId) {
        return QuarkusTransaction.joiningExisting().call(() -> assignments.getGrants(userId));
    }

    /** Drops the request's cached grants after an assignment changed. */
    public void forget() {
        if (Arc.container().requestContext().isActive()) {
            grants.set(null);
        }
    }

    public boolean hasModelPerm(Permission permission) {
        return isSuperuser() || grants().stream()
                .anyMatch(g -> g.codename().equals(permission.codename()) && g.domainId() == null && g.objectId() == null);
    }

    /** pulp's {@code has_domain_perms}: always false while domains are disabled (global_access_conditions.py). */
    public boolean hasDomainPerm(Permission permission, UUID domainId) {
        if (isSuperuser()) {
            return true;
        }
        if (!domains.enabled() || domainId == null || !permission.model().domainScoped()) {
            return false;
        }
        return grants().stream().anyMatch(g -> g.codename().equals(permission.codename()) && domainId.equals(g.domainId()));
    }

    public boolean hasObjPerm(Permission permission, Model model, Object objectId) {
        if (isSuperuser()) {
            return true;
        }
        if (objectId == null || permission.model() != model) {
            return false;
        }
        String id = objectId.toString();
        return grants().stream().anyMatch(g -> g.codename().equals(permission.codename())
                && model.label().equals(g.objectType()) && id.equals(g.objectId()));
    }

    public boolean hasModelOrDomainPerm(Permission permission, UUID domainId) {
        return hasModelPerm(permission) || hasDomainPerm(permission, domainId);
    }

    public boolean hasModelOrObjPerm(Permission permission, Model model, Object objectId) {
        return hasModelPerm(permission) || hasObjPerm(permission, model, objectId);
    }

    public boolean hasModelOrDomainOrObjPerm(Permission permission, UUID domainId, Model model, Object objectId) {
        return hasModelPerm(permission) || hasDomainPerm(permission, domainId) || hasObjPerm(permission, model, objectId);
    }

    /**
     * pulp's {@code get_objects_for_user}: whether the caller sees every object of the permission's
     * model in the domain ({@code all}), or only the ids of {@code ids} (object-level grants).
     */
    public record Scope(boolean all, Set<UUID> ids) {
        public boolean allows(UUID id) {
            return all || ids.contains(id);
        }
    }

    public Scope scope(Permission permission, UUID domainId) {
        if (isSuperuser()) {
            return new Scope(true, Set.of());
        }
        return scopeOf(grants(), permission, domainId);
    }

    /**
     * The scope of another user, outside their request (a task they dispatched, as pulp's purge
     * runs {@code get_objects_for_user} for the task's user).
     */
    public Scope scopeFor(UUID userId, boolean superuser, Permission permission, UUID domainId) {
        if (superuser) {
            return new Scope(true, Set.of());
        }
        if (userId == null) {
            return new Scope(false, Set.of());
        }
        return scopeOf(load(userId), permission, domainId);
    }

    private static Scope scopeOf(List<Grant> grants, Permission permission, UUID domainId) {
        String codename = permission.codename();
        boolean all = grants.stream().anyMatch(g -> g.codename().equals(codename) && (
                (g.domainId() == null && g.objectId() == null)
                        || (domainId != null && permission.model().domainScoped() && domainId.equals(g.domainId()))));
        if (all) {
            return new Scope(true, Set.of());
        }
        Set<UUID> ids = grants.stream()
                .filter(g -> g.codename().equals(codename) && permission.model().label().equals(g.objectType()))
                .map(g -> UUID.fromString(g.objectId()))
                .collect(Collectors.toUnmodifiableSet());
        return new Scope(false, ids);
    }

    /** The caller's model-level (global) permission codenames. */
    public Set<String> modelPermissions() {
        if (isSuperuser()) {
            return Permission.codenames(Set.of(Permission.values()));
        }
        return grants().stream().filter(g -> g.domainId() == null && g.objectId() == null).map(Grant::codename)
                .collect(Collectors.toCollection(TreeSet::new));
    }

    /**
     * Every permission the caller holds in a domain: global ones, domain-level ones and those on the
     * Domain object itself. What the UI gates a domain's pages with.
     */
    public Set<String> effectivePermissions(UUID domainId) {
        if (isSuperuser()) {
            return Permission.codenames(Set.of(Permission.values()));
        }
        String id = domainId.toString();
        boolean domainLevel = domains.enabled();
        return grants().stream()
                .filter(g -> (g.domainId() == null && g.objectId() == null)
                        || (domainLevel && domainId.equals(g.domainId())
                            && Permission.byCodename(g.codename()).map(p -> p.model().domainScoped()).orElse(false))
                        || (Model.DOMAIN.label().equals(g.objectType()) && id.equals(g.objectId())
                            && Objects.equals(g.permissionType(), Model.DOMAIN.label())))
                .map(Grant::codename)
                .collect(Collectors.toCollection(TreeSet::new));
    }

    /** The object-level permission codenames the caller holds on one object (pulp's {@code my_permissions}). */
    public Set<String> objectPermissions(Model model, Object objectId) {
        if (isSuperuser()) {
            return Set.of(Permission.values()).stream().filter(p -> p.model() == model).map(Permission::codename)
                    .collect(Collectors.toCollection(TreeSet::new));
        }
        String id = objectId.toString();
        return grants().stream().filter(g -> model.label().equals(g.objectType()) && id.equals(g.objectId()))
                .map(Grant::codename).collect(Collectors.toCollection(TreeSet::new));
    }
}
