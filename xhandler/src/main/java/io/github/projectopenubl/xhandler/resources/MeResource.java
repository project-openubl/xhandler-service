package io.github.projectopenubl.xhandler.resources;

import io.github.projectopenubl.xhandler.managers.UserManager;
import io.github.projectopenubl.xhandler.models.UserModel;
import io.github.projectopenubl.xhandler.representations.idm.MeRepresentation;
import io.github.projectopenubl.xhandler.security.CurrentActor;
import io.github.projectopenubl.xhandler.security.IamAccess;
import io.github.projectopenubl.xhandler.security.Permission;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import java.util.List;
import org.eclipse.microprofile.openapi.annotations.Operation;

/** The caller: their mirrored user and global permissions (DESIGN.md §6). */
@Path("/{domain}/api/v1/me")
public class MeResource {

    private final CurrentActor currentActor;
    private final UserManager users;
    private final IamAccess iam;

    public MeResource(CurrentActor currentActor, UserManager users, IamAccess iam) {
        this.currentActor = currentActor;
        this.users = users;
        this.iam = iam;
    }

    @Operation(operationId = "getMe", summary = "El usuario que llama y sus permisos globales")
    @GET
    @Transactional
    public MeRepresentation get() {
        UserModel user = users.getUser(currentActor.userId());
        List<String> permissions = List.copyOf(Permission.globalOnly(iam.globalPermissions()));
        return new MeRepresentation(user.id(), user.username(), user.email(), user.firstName(), user.lastName(), iam.isPlatformAdmin(),
                permissions);
    }
}
