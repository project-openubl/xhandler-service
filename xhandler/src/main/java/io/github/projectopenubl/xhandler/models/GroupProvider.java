package io.github.projectopenubl.xhandler.models;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Storage of {@link GroupModel}s and their users (global); every method joins the caller's transaction. */
public interface GroupProvider {

    /** How many users and role assignments (any scope) a group has, for its detail. */
    record GroupCounts(long users, long roles) {}

    Optional<GroupModel> getGroup(UUID id);

    GroupCounts getGroupCounts(UUID id);

    Optional<GroupModel> getGroupByName(String name);

    /** Groups by name fragment (case-insensitive), by name. */
    List<GroupModel> getGroups(String name, io.github.projectopenubl.xhandler.models.jpa.filters.ListQuery query, int offset, int limit);

    long countGroups(String name, io.github.projectopenubl.xhandler.models.jpa.filters.ListQuery query);

    /** Creates the group; false if the name is taken. */
    boolean addGroup(UUID id, String name);

    /** Renames the group; false if another group has the name. */
    boolean renameGroup(UUID id, String name);

    void deleteGroup(UUID id);

    /** The group's users matching pulp's user filters and the base ones. */
    List<UserModel> getGroupUsers(UUID groupId, io.github.projectopenubl.xhandler.models.jpa.filters.ListQuery query, int offset, int limit);

    long countGroupUsers(UUID groupId, io.github.projectopenubl.xhandler.models.jpa.filters.ListQuery query);

    /** Adds the user to the group; false if already in it. */
    boolean addGroupUser(UUID groupId, UUID userId);

    /** Removes the user from the group; false if not in it. */
    boolean removeGroupUser(UUID groupId, UUID userId);
}
