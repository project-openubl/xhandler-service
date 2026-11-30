package io.github.projectopenubl.xhandler.security;

import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.enterprise.context.RequestScoped;
import java.util.UUID;
import org.eclipse.microprofile.jwt.JsonWebToken;

/**
 * The authenticated caller of the current request, from its OIDC access token, and its {@code
 * app_user} row once {@link UserSyncFilter} mirrored it (DESIGN.md §6).
 */
@RequestScoped
public class CurrentActor {

    /** The claims xhandler mirrors into {@code app_user}. */
    public record Claims(String kind, String subject, String username, String email, String firstName, String lastName) {}

    private final SecurityIdentity identity;
    private final JsonWebToken token;
    private UUID userId;

    public CurrentActor(SecurityIdentity identity, JsonWebToken token) {
        this.identity = identity;
        this.token = token;
    }

    public boolean isAuthenticated() {
        return !identity.isAnonymous() && token.getSubject() != null;
    }

    public Actor get() {
        if (!isAuthenticated()) {
            throw new ApiException(401, "unauthorized", "Se requiere autenticación.");
        }
        if (isClient()) {
            return new Actor("client", token.getClaim("azp"), false, userId);
        }
        Object verified = token.getClaim("email_verified");
        return new Actor("user", token.getSubject(), Boolean.TRUE.equals(verified) || "true".equals(String.valueOf(verified)), userId);
    }

    /** The caller's {@code app_user} id: 401 without a token, 403 if it was never mirrored. */
    public UUID userId() {
        get();
        if (userId == null) {
            throw ApiException.forbidden();
        }
        return userId;
    }

    /** Whether the caller holds the Keycloak realm role {@code platform-admin}. */
    public boolean isPlatformAdmin() {
        return isAuthenticated() && identity.hasRole(PlatformAdmin.ROLE);
    }

    public Claims claims() {
        Actor actor = get();
        if (!actor.isUser()) {
            return new Claims(actor.kind(), actor.subject(), "service-account-" + actor.subject(), null, null, null);
        }
        String username = token.getClaim("preferred_username");
        return new Claims(actor.kind(), actor.subject(), username == null ? actor.subject() : username, token.getClaim("email"),
                token.getClaim("given_name"), token.getClaim("family_name"));
    }

    public void setUserId(UUID userId) {
        this.userId = userId;
    }

    // A Keycloak service account (client credentials) token carries client_id = azp and the
    // username "service-account-<azp>". All three must agree: a person can't pick a username to
    // become a client.
    private boolean isClient() {
        String clientId = token.getClaim("client_id");
        String azp = token.getClaim("azp");
        String username = token.getClaim("preferred_username");
        return clientId != null && clientId.equals(azp) && ("service-account-" + azp).equals(username);
    }
}
