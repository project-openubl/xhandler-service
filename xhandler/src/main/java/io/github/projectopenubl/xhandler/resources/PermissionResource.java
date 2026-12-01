package io.github.projectopenubl.xhandler.resources;

import io.github.projectopenubl.xhandler.representations.idm.PermissionRepresentation;
import io.github.projectopenubl.xhandler.security.CurrentActor;
import io.github.projectopenubl.xhandler.security.Permission;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import java.util.Arrays;
import java.util.List;
import org.eclipse.microprofile.openapi.annotations.Operation;

/** The permission catalog (DESIGN.md §6), for building custom roles. */
@Path("/{domain}/api/v1/permissions")
public class PermissionResource {

    private final CurrentActor currentActor;

    public PermissionResource(CurrentActor currentActor) {
        this.currentActor = currentActor;
    }

    @Operation(operationId = "listPermissions", summary = "El catálogo de permisos")
    @GET
    public List<PermissionRepresentation> list() {
        currentActor.get();
        return Arrays.stream(Permission.values())
                .map(p -> new PermissionRepresentation(p.codename(), p.description(), p.model().label()))
                .toList();
    }
}
