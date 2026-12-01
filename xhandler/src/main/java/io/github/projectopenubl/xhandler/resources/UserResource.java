package io.github.projectopenubl.xhandler.resources;

import io.github.projectopenubl.xhandler.managers.RoleAssignmentManager;
import io.github.projectopenubl.xhandler.managers.UserManager;
import io.github.projectopenubl.xhandler.models.RoleAssignmentProvider.Principal;
import io.github.projectopenubl.xhandler.representations.idm.PageRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.RoleAssignmentRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.RoleAssignmentRequestRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.UserRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.UserUpdateRepresentation;
import io.github.projectopenubl.xhandler.security.CurrentActor;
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

/**
 * Users mirrored from Keycloak and their role assignments (pulpcore's users and user roles,
 * DESIGN.md §6). Keycloak owns identities: there is no create or delete here.
 */
@Path("/{domain}/api/v1/users")
public class UserResource {

    private final UserManager users;
    private final RoleAssignmentManager assignments;
    private final IamAccess iam;
    private final CurrentActor currentActor;

    public UserResource(UserManager users, RoleAssignmentManager assignments, IamAccess iam, CurrentActor currentActor) {
        this.users = users;
        this.assignments = assignments;
        this.iam = iam;
        this.currentActor = currentActor;
    }

    @Operation(operationId = "listUsers", summary = "Lista los usuarios (permiso xhandler.view_user)")
    @GET
    @Transactional
    public PageRepresentation<UserRepresentation> list(
            @Parameter(description = "Parte del nombre de usuario (sin distinguir mayúsculas).") @QueryParam("username") String username,
            @Parameter(description = "Correo exacto.") @QueryParam("email") String email,
            @QueryParam("is_active") Boolean active,
            @QueryParam("limit") Integer limit, @QueryParam("offset") Integer offset) {
        iam.require(Permission.VIEW_USER);
        int size = PageRepresentation.limit(limit);
        int from = PageRepresentation.offset(offset);
        return PageRepresentation.of(users.list(username, email, active, from, size), users.count(username, email, active), size, from);
    }

    @Operation(operationId = "getUser", summary = "Un usuario con sus grupos (permiso xhandler.view_user)")
    @GET
    @Path("/{userId}")
    @Transactional
    public UserRepresentation get(@PathParam("userId") UUID userId) {
        iam.require(Permission.VIEW_USER);
        return users.get(userId);
    }

    @APIResponse(responseCode = "200", description = "Usuario actualizado.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = UserRepresentation.class)))
    @APIResponse(responseCode = "409", description = "Nadie puede desactivarse a sí mismo (cannot_deactivate_self).",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "updateUser", summary = "Activa o desactiva un usuario (permiso xhandler.change_user)")
    @PATCH
    @Path("/{userId}")
    @Transactional
    public UserRepresentation update(@PathParam("userId") UUID userId, @Valid UserUpdateRepresentation request) {
        iam.require(Permission.CHANGE_USER);
        return users.setActive(userId, request.isActive(), currentActor.userId());
    }

    @Operation(operationId = "listUserRoles", summary = "Roles asignados a un usuario (permiso xhandler.manage_roles_user)")
    @GET
    @Path("/{userId}/roles")
    @Transactional
    public PageRepresentation<RoleAssignmentRepresentation> listRoles(@PathParam("userId") UUID userId,
            @Parameter(description = "Parte del nombre del rol.") @QueryParam("role") String role,
            @Parameter(description = "Nombre del dominio; vacío: solo las asignaciones globales.") @QueryParam("domain") String domain,
            @QueryParam("limit") Integer limit, @QueryParam("offset") Integer offset) {
        int size = PageRepresentation.limit(limit);
        int from = PageRepresentation.offset(offset);
        return PageRepresentation.of(assignments.list(Principal.USER, userId, role, domain, from, size),
                assignments.count(Principal.USER, userId, role, domain), size, from);
    }

    @APIResponse(responseCode = "201", description = "Rol asignado.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = RoleAssignmentRepresentation.class)))
    @APIResponse(responseCode = "403", description = "Sin permiso, o el rol tiene permisos que usted no tiene (permission_escalation).",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @APIResponse(responseCode = "409", description = "El usuario ya tiene el rol ahí (role_assigned).",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @APIResponse(responseCode = "422", description = "Rol desconocido (unknown_role).",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "addUserRole",
            summary = "Asigna un rol a un usuario, en un dominio o global (xhandler.manage_roles_user, o xhandler.manage_roles_domain en el dominio)")
    @POST
    @Path("/{userId}/roles")
    @Transactional
    public Response addRole(@PathParam("userId") UUID userId, @Valid RoleAssignmentRequestRepresentation request) {
        return Response.status(201).entity(assignments.assign(Principal.USER, userId, request.role(), request.domain())).build();
    }

    @APIResponse(responseCode = "204", description = "Asignación eliminada.")
    @APIResponse(responseCode = "409", description = "Es el último propietario directo del dominio (last_owner).",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "removeUserRole", summary = "Quita un rol asignado a un usuario")
    @DELETE
    @Path("/{userId}/roles/{assignmentId}")
    @Transactional
    public Response removeRole(@PathParam("userId") UUID userId, @PathParam("assignmentId") UUID assignmentId) {
        assignments.unassign(Principal.USER, userId, assignmentId);
        return Response.noContent().build();
    }
}
