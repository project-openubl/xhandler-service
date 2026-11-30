package io.github.projectopenubl.xhandler.security;

import io.github.projectopenubl.xhandler.models.RoleAssignmentProvider;
import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import java.util.Set;
import java.util.TreeSet;

/**
 * Checks global permissions (users, groups, roles; DESIGN.md §6): those of the caller's global role
 * assignments. A platform administrator (Keycloak realm role {@code platform-admin}) holds them all,
 * like pulpcore's superuser, but no domain data through this.
 */
@ApplicationScoped
public class IamAccess {

    private final CurrentActor currentActor;
    private final RoleAssignmentProvider assignments;

    public IamAccess(CurrentActor currentActor, RoleAssignmentProvider assignments) {
        this.currentActor = currentActor;
        this.assignments = assignments;
    }

    public boolean isPlatformAdmin() {
        return currentActor.isPlatformAdmin();
    }

    /** The caller's global permission codenames (every assignment without a domain). */
    @Transactional
    public Set<String> globalPermissions() {
        Actor actor = currentActor.get();
        if (actor.userId() == null) {
            return Set.of();
        }
        return new TreeSet<>(assignments.getGlobalPermissions(actor.userId()));
    }

    @Transactional
    public boolean has(Permission permission) {
        return isPlatformAdmin() || globalPermissions().contains(permission.codename());
    }

    /** 403 unless the caller holds {@code permission} globally or is a platform administrator. */
    @Transactional
    public void require(Permission permission) {
        currentActor.get();
        if (!has(permission)) {
            throw ApiException.forbidden();
        }
    }
}
