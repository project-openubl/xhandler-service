package io.github.projectopenubl.xhandler.managers;

import io.github.projectopenubl.xhandler.models.GroupModel;
import io.github.projectopenubl.xhandler.models.UserModel;
import io.github.projectopenubl.xhandler.models.UserProvider;
import io.github.projectopenubl.xhandler.representations.idm.GroupRefRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.UserRepresentation;
import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import io.github.projectopenubl.xhandler.security.CurrentActor;
import io.github.projectopenubl.xhandler.utils.Ids;
import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jboss.logging.Logger;

/**
 * Users mirrored from Keycloak (DESIGN.md §6). Keycloak owns identities: xhandler never creates or
 * deletes them, it refreshes them from each token and can deactivate one.
 */
@ApplicationScoped
public class UserManager {

    private static final Logger LOG = Logger.getLogger(UserManager.class);

    /** {@code last_login} is refreshed at most this often, unless the claims changed. */
    static final Duration LOGIN_REFRESH = Duration.ofMinutes(5);

    /** The caller's row and whether it may use the API. */
    public record Synced(UUID id, boolean active) {}

    private final UserProvider users;
    private final IamAudit audit;

    public UserManager(UserProvider users, IamAudit audit) {
        this.users = users;
        this.audit = audit;
    }

    /** Inserts or refreshes the caller's {@code app_user} row in a transaction of its own. */
    public Synced sync(CurrentActor.Claims claims) {
        String username = claims.username();
        if ("user".equals(claims.kind()) && username.startsWith("service-account-")) {
            // A person can't take a machine client's username
            username = "user-" + username;
        }
        UserProvider.UserClaims wanted = new UserProvider.UserClaims(claims.kind(), claims.subject(), username, claims.email(),
                claims.firstName(), claims.lastName());
        return QuarkusTransaction.requiringNew().call(() -> {
            UserModel user = users.getUserBySubject(wanted.kind(), wanted.subject()).orElse(null);
            if (user == null || changed(user, wanted)) {
                user = users.upsertUser(Ids.newId(), wanted);
                LOG.debugf("synced user %s", user.username());
            }
            return new Synced(user.id(), user.active());
        });
    }

    private static boolean changed(UserModel user, UserProvider.UserClaims claims) {
        return !Objects.equals(user.username(), claims.username()) || !Objects.equals(user.email(), claims.email())
                || !Objects.equals(user.firstName(), claims.firstName()) || !Objects.equals(user.lastName(), claims.lastName())
                || user.lastLogin() == null || user.lastLogin().isBefore(Instant.now().minus(LOGIN_REFRESH));
    }

    @Transactional(Transactional.TxType.MANDATORY)
    public UserModel getUser(UUID id) {
        return users.getUser(id).orElseThrow(ApiException::notFound);
    }

    /** The user named {@code username}, or 422: assignments and groups name users who logged in at least once. */
    @Transactional(Transactional.TxType.MANDATORY)
    public UserModel getUserByUsername(String username) {
        return users.getUserByUsername(username == null ? "" : username.strip())
                .orElseThrow(() -> ApiException.invalid("unknown_user", "No existe el usuario " + username + ".",
                        "El usuario debe haber ingresado al menos una vez."));
    }

    @Transactional(Transactional.TxType.MANDATORY)
    public long count(String username, String email, Boolean active, io.github.projectopenubl.xhandler.models.jpa.filters.ListQuery query) {
        return users.countUsers(username, email, active, query);
    }

    public List<UserRepresentation> list(String username, String email, Boolean active,
            io.github.projectopenubl.xhandler.models.jpa.filters.ListQuery query, int offset, int limit) {
        List<UserModel> page = users.getUsers(username, email, active, query, offset, limit);
        Map<UUID, List<GroupModel>> groups = users.getGroupsOfUsers(page.stream().map(UserModel::id).toList());
        return page.stream().map(u -> toRepresentation(u, groups.getOrDefault(u.id(), List.of()), null)).toList();
    }

    @Transactional(Transactional.TxType.MANDATORY)
    public UserRepresentation get(UUID id) {
        UserModel user = getUser(id);
        return toRepresentation(user, users.getGroupsOfUsers(List.of(id)).getOrDefault(id, List.of()), users.countUserRoles(id));
    }

    /** Activates or deactivates a user; nobody deactivates themselves (they'd lock themselves out). */
    @Transactional(Transactional.TxType.MANDATORY)
    public UserRepresentation setActive(UUID id, boolean active, UUID callerId) {
        UserModel user = getUser(id);
        if (!active && id.equals(callerId)) {
            throw ApiException.conflict("cannot_deactivate_self", "No puede desactivar su propio usuario.");
        }
        if (user.active() != active) {
            users.setActive(id, active);
            audit.record(active ? "user.activated" : "user.deactivated", "user", id, Map.of("username", user.username()));
        }
        return get(id);
    }

    /** {@code roleCount} is null on lists: counts are for the detail only. */
    public static UserRepresentation toRepresentation(UserModel u, List<GroupModel> groups, Long roleCount) {
        return new UserRepresentation(io.github.projectopenubl.xhandler.resources.ApiPaths.userHref(u.id()),
                io.github.projectopenubl.xhandler.utils.Prn.user(u.id()), u.id(), u.kind(), u.username(), u.email(), u.firstName(), u.lastName(), u.active(), u.dateJoined(),
                u.lastLogin(), groups.stream().map(g -> new GroupRefRepresentation(g.id(), g.name())).toList(), roleCount);
    }
}
