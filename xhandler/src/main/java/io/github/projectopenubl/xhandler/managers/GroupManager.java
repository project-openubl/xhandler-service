package io.github.projectopenubl.xhandler.managers;

import io.github.projectopenubl.xhandler.models.GroupModel;
import io.github.projectopenubl.xhandler.models.GroupProvider;
import io.github.projectopenubl.xhandler.models.UserModel;
import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import io.github.projectopenubl.xhandler.utils.Ids;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import java.util.UUID;
import java.util.Map;

/** Groups of users, global like pulpcore's (DESIGN.md §6). Every method joins the caller's transaction. */
@ApplicationScoped
@Transactional(Transactional.TxType.MANDATORY)
public class GroupManager {

    private final GroupProvider groups;
    private final UserManager users;
    private final IamAudit audit;

    public GroupManager(GroupProvider groups, UserManager users, IamAudit audit) {
        this.groups = groups;
        this.users = users;
        this.audit = audit;
    }

    public GroupModel getGroup(UUID id) {
        return groups.getGroup(id).orElseThrow(ApiException::notFound);
    }

    public GroupModel create(String name) {
        UUID id = Ids.newId();
        if (!groups.addGroup(id, name.strip())) {
            throw nameTaken();
        }
        audit.record("group.created", "group", id, Map.of("name", name.strip()));
        return getGroup(id);
    }

    public GroupModel rename(UUID id, String name) {
        GroupModel group = getGroup(id);
        if (!group.name().equals(name.strip()) && !groups.renameGroup(id, name.strip())) {
            throw nameTaken();
        }
        if (!group.name().equals(name.strip())) {
            audit.record("group.renamed", "group", id, Map.of("from", group.name(), "to", name.strip()));
        }
        return getGroup(id);
    }

    public void delete(UUID id) {
        GroupModel group = getGroup(id);
        groups.deleteGroup(id);
        audit.record("group.deleted", "group", id, Map.of("name", group.name()));
    }

    public UserModel addUser(UUID groupId, String username) {
        getGroup(groupId);
        UserModel user = users.getUserByUsername(username);
        groups.addGroupUser(groupId, user.id());
        audit.record("group.user_added", "group", groupId, Map.of("user", user.username()));
        return user;
    }

    public void removeUser(UUID groupId, UUID userId) {
        getGroup(groupId);
        if (!groups.removeGroupUser(groupId, userId)) {
            throw ApiException.notFound();
        }
        audit.record("group.user_removed", "group", groupId, Map.of("user_id", userId));
    }

    private static ApiException nameTaken() {
        return ApiException.conflict("name_taken", "Ya existe un grupo con ese nombre.");
    }
}
