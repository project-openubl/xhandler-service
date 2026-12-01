package io.github.projectopenubl.xhandler.security;

import io.github.projectopenubl.xhandler.resources.ApiPaths;

import io.github.projectopenubl.xhandler.managers.UserManager;
import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import jakarta.ws.rs.container.ContainerRequestContext;
import org.jboss.resteasy.reactive.server.ServerRequestFilter;

/**
 * Mirrors the caller into {@code app_user} on every authenticated API request (pulpcore keeps
 * Django users; ours come from Keycloak tokens, DESIGN.md §6) and refuses deactivated users on the
 * {@code /api/v1} API, public endpoints aside.
 */
public class UserSyncFilter {

    private final CurrentActor currentActor;
    private final UserManager users;

    public UserSyncFilter(CurrentActor currentActor, UserManager users) {
        this.currentActor = currentActor;
        this.users = users;
    }

    @ServerRequestFilter
    public void sync(ContainerRequestContext context) {
        String path = context.getUriInfo().getRequestUri().getRawPath();
        if (ApiPaths.isPublic(path) || !currentActor.isAuthenticated()) {
            return;
        }
        UserManager.Synced synced = users.sync(currentActor.claims());
        currentActor.setUserId(synced.id());
        if (!synced.active() && !ApiPaths.isAdmin(path)) {
            throw new ApiException(403, "user_inactive", "Tu usuario está desactivado.");
        }
    }
}
