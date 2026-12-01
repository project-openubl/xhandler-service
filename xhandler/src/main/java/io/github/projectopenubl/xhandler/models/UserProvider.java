package io.github.projectopenubl.xhandler.models;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Storage of {@link UserModel}s ({@code app_user}, global); every method joins the caller's transaction. */
public interface UserProvider {

    /** What the token says about a user, mirrored on each request. */
    record UserClaims(String kind, String subject, String username, String email, String firstName, String lastName) {}

    Optional<UserModel> getUserBySubject(String kind, String subject);

    /**
     * Inserts or refreshes the user of {@code claims} and stamps {@code last_login}. A username held
     * by another (deleted and recreated) Keycloak identity is moved aside first: renamed
     * {@code username~<id prefix>}, deactivated and without email; its assignments stay with it.
     */
    UserModel upsertUser(UUID newId, UserClaims claims);

    Optional<UserModel> getUser(UUID id);

    /** The user's own role assignments (any scope), not those of their groups. */
    long countUserRoles(UUID id);

    Optional<UserModel> getUserByUsername(String username);

    /** Users by username fragment (case-insensitive), exact email and state, by username. */
    List<UserModel> getUsers(String username, String email, Boolean active, io.github.projectopenubl.xhandler.models.jpa.filters.ListQuery query,
            int offset, int limit);

    long countUsers(String username, String email, Boolean active, io.github.projectopenubl.xhandler.models.jpa.filters.ListQuery query);

    void setActive(UUID id, boolean active);

    /** Active users whose username is {@code q} or whose email is {@code q} (case-insensitive), exact matches only. */
    List<UserModel> getUsersExact(String q);

    /** The groups of each user in {@code userIds}. */
    Map<UUID, List<GroupModel>> getGroupsOfUsers(Collection<UUID> userIds);
}
