package io.github.projectopenubl.xhandler.security.policy;

import io.github.projectopenubl.xhandler.models.GroupModel;
import io.github.projectopenubl.xhandler.models.UserModel;
import io.github.projectopenubl.xhandler.models.UserProvider;
import io.github.projectopenubl.xhandler.security.CurrentActor;
import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.List;
import java.util.UUID;

/** The caller as drf-access-policy's {@code group:<name>} and {@code id:<id>} principals see them. */
@ApplicationScoped
public class PolicyPrincipals {

    private final CurrentActor currentActor;
    private final UserProvider users;

    public PolicyPrincipals(CurrentActor currentActor, UserProvider users) {
        this.currentActor = currentActor;
        this.users = users;
    }

    /** Whether the caller belongs to the group named {@code name}. */
    public boolean inGroup(String name) {
        UUID userId = currentActor.get().userId();
        if (userId == null) {
            return false;
        }
        List<GroupModel> groups = QuarkusTransaction.joiningExisting()
                .call(() -> users.getGroupsOfUsers(List.of(userId)).getOrDefault(userId, List.of()));
        return groups.stream().anyMatch(g -> g.name().equals(name));
    }

    /** Whether the caller is the user {@code id} (their id, or their username). */
    public boolean is(String id) {
        UUID userId = currentActor.get().userId();
        if (userId == null) {
            return false;
        }
        if (userId.toString().equals(id)) {
            return true;
        }
        return QuarkusTransaction.joiningExisting().call(() -> users.getUser(userId)).map(UserModel::username)
                .filter(id::equals).isPresent();
    }
}
