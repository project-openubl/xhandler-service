package io.github.projectopenubl.xhandler.resources;

import io.github.projectopenubl.xhandler.managers.RoleManager;
import io.github.projectopenubl.xhandler.models.RoleProvider;
import io.github.projectopenubl.xhandler.representations.idm.PageRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.RoleRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.RoleRequestRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.RoleUpdateRepresentation;
import io.github.projectopenubl.xhandler.security.IamAccess;
import io.github.projectopenubl.xhandler.security.Permission;
import jakarta.transaction.Transactional;
import jakarta.validation.Valid;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Response;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;

/** Roles: built-in (locked) and custom permission sets (pulpcore's roles, DESIGN.md §6). */
@Path("/{domain}/api/v1/roles")
public class RoleResource {

    private final RoleManager roleManager;
    private final RoleProvider roles;
    private final IamAccess iam;

    public RoleResource(RoleManager roleManager, RoleProvider roles, IamAccess iam) {
        this.roleManager = roleManager;
        this.roles = roles;
        this.iam = iam;
    }

    @Operation(operationId = "listRoles", summary = "Lista los roles (permiso xhandler.view_role)")
    @GET
    @Transactional
    public PageRepresentation<RoleRepresentation> list(
            @Parameter(description = "Parte del nombre (sin distinguir mayúsculas).") @QueryParam("name") String name,
            @QueryParam("locked") Boolean locked,
            @QueryParam("limit") Integer limit, @QueryParam("offset") Integer offset) {
        iam.require(Permission.VIEW_ROLE);
        int size = PageRepresentation.limit(limit);
        int from = PageRepresentation.offset(offset);
        return PageRepresentation.of(roles.getRoles(name, locked, from, size).stream().map(RoleManager::toRepresentation).toList(),
                roles.countRoles(name, locked), size, from);
    }

    @APIResponse(responseCode = "201", description = "Rol creado.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = RoleRepresentation.class)))
    @APIResponse(responseCode = "409", description = "Ya existe un rol con ese nombre (name_taken).",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @APIResponse(responseCode = "400", description = "Permiso desconocido (unknown_permission) o nombre inválido.",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "createRole", summary = "Crea un rol (permiso xhandler.add_role)")
    @POST
    @Transactional
    public Response create(@Valid RoleRequestRepresentation request) {
        iam.require(Permission.ADD_ROLE);
        return Response.status(201).entity(RoleManager.toRepresentation(roleManager.create(request))).build();
    }

    @Operation(operationId = "getRole", summary = "Un rol (permiso xhandler.view_role)")
    @GET
    @Path("/{roleId}")
    @Transactional
    public RoleRepresentation get(@PathParam("roleId") UUID roleId) {
        iam.require(Permission.VIEW_ROLE);
        return RoleManager.toRepresentation(roleManager.getRole(roleId));
    }

    @APIResponse(responseCode = "200", description = "Rol actualizado.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = RoleRepresentation.class)))
    @APIResponse(responseCode = "403", description = "Sin permiso, o el rol está bloqueado (role_locked).",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @APIResponse(responseCode = "409", description = "Ya existe un rol con ese nombre (name_taken).",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @APIResponse(responseCode = "400", description = "Permiso desconocido (unknown_permission) o nombre inválido.",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "updateRole", summary = "Cambia un rol no bloqueado (permiso xhandler.change_role)")
    @PATCH
    @Path("/{roleId}")
    @Transactional
    public RoleRepresentation update(@PathParam("roleId") UUID roleId, @Valid RoleUpdateRepresentation request) {
        iam.require(Permission.CHANGE_ROLE);
        return RoleManager.toRepresentation(roleManager.update(roleId, request));
    }

    @APIResponse(responseCode = "204", description = "Rol eliminado, con sus asignaciones.")
    @APIResponse(responseCode = "403", description = "Sin permiso, o el rol está bloqueado (role_locked).",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "deleteRole", summary = "Elimina un rol no bloqueado (permiso xhandler.delete_role)")
    @DELETE
    @Path("/{roleId}")
    @Transactional
    public Response delete(@PathParam("roleId") UUID roleId) {
        iam.require(Permission.DELETE_ROLE);
        roleManager.delete(roleId);
        return Response.noContent().build();
    }
}
