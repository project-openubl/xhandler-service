package io.github.projectopenubl.xhandler.resources;

import io.github.projectopenubl.xhandler.managers.GroupManager;
import io.github.projectopenubl.xhandler.managers.RoleAssignmentManager;
import io.github.projectopenubl.xhandler.models.GroupModel;
import io.github.projectopenubl.xhandler.models.GroupProvider;
import io.github.projectopenubl.xhandler.models.RoleAssignmentProvider.Principal;
import io.github.projectopenubl.xhandler.models.UserModel;
import io.github.projectopenubl.xhandler.representations.idm.GroupRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.GroupRequestRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.GroupUserRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.GroupUserRequestRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.PageRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.RoleAssignmentRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.RoleAssignmentRequestRepresentation;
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

/** Groups of users, their users and their role assignments (pulpcore's groups, DESIGN.md §6). */
@Path("/{domain}/api/v1/groups")
public class GroupResource {

    private final GroupManager groupManager;
    private final GroupProvider groups;
    private final RoleAssignmentManager assignments;
    private final IamAccess iam;

    public GroupResource(GroupManager groupManager, GroupProvider groups, RoleAssignmentManager assignments, IamAccess iam) {
        this.groupManager = groupManager;
        this.groups = groups;
        this.assignments = assignments;
        this.iam = iam;
    }

    @Operation(operationId = "listGroups", summary = "Lista los grupos (permiso xhandler.view_group)")
    @GET
    @Transactional
    public PageRepresentation<GroupRepresentation> list(
            @Parameter(description = "Parte del nombre (sin distinguir mayúsculas).") @QueryParam("name") String name,
            @QueryParam("limit") Integer limit, @QueryParam("offset") Integer offset) {
        iam.require(Permission.VIEW_GROUP);
        int size = PageRepresentation.limit(limit);
        int from = PageRepresentation.offset(offset);
        return PageRepresentation.of(groups.getGroups(name, from, size).stream().map(g -> toRepresentation(g, null)).toList(), groups.countGroups(name),
                size, from);
    }

    @APIResponse(responseCode = "201", description = "Grupo creado.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = GroupRepresentation.class)))
    @APIResponse(responseCode = "409", description = "Ya existe un grupo con ese nombre (name_taken).",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "createGroup", summary = "Crea un grupo (permiso xhandler.add_group)")
    @POST
    @Transactional
    public Response create(@Valid GroupRequestRepresentation request) {
        iam.require(Permission.ADD_GROUP);
        return Response.status(201).entity(detail(groupManager.create(request.name()))).build();
    }

    @Operation(operationId = "getGroup", summary = "Un grupo (permiso xhandler.view_group)")
    @GET
    @Path("/{groupId}")
    @Transactional
    public GroupRepresentation get(@PathParam("groupId") UUID groupId) {
        iam.require(Permission.VIEW_GROUP);
        return detail(groupManager.getGroup(groupId));
    }

    @APIResponse(responseCode = "200", description = "Grupo renombrado.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = GroupRepresentation.class)))
    @APIResponse(responseCode = "409", description = "Ya existe un grupo con ese nombre (name_taken).",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "updateGroup", summary = "Renombra un grupo (permiso xhandler.change_group)")
    @PATCH
    @Path("/{groupId}")
    @Transactional
    public GroupRepresentation update(@PathParam("groupId") UUID groupId, @Valid GroupRequestRepresentation request) {
        iam.require(Permission.CHANGE_GROUP);
        return detail(groupManager.rename(groupId, request.name()));
    }

    @APIResponse(responseCode = "204", description = "Grupo eliminado, con sus asignaciones de roles.")
    @Operation(operationId = "deleteGroup", summary = "Elimina un grupo (permiso xhandler.delete_group)")
    @DELETE
    @Path("/{groupId}")
    @Transactional
    public Response delete(@PathParam("groupId") UUID groupId) {
        iam.require(Permission.DELETE_GROUP);
        groupManager.delete(groupId);
        return Response.noContent().build();
    }

    @Operation(operationId = "listGroupUsers", summary = "Usuarios de un grupo (permiso xhandler.view_group)")
    @GET
    @Path("/{groupId}/users")
    @Transactional
    public PageRepresentation<GroupUserRepresentation> listUsers(@PathParam("groupId") UUID groupId,
            @QueryParam("limit") Integer limit, @QueryParam("offset") Integer offset) {
        iam.require(Permission.VIEW_GROUP);
        groupManager.getGroup(groupId);
        int size = PageRepresentation.limit(limit);
        int from = PageRepresentation.offset(offset);
        return PageRepresentation.of(groups.getGroupUsers(groupId, from, size).stream().map(GroupResource::toRepresentation).toList(),
                groups.countGroupUsers(groupId), size, from);
    }

    @APIResponse(responseCode = "201", description = "Usuario agregado al grupo (o ya estaba).",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = GroupUserRepresentation.class)))
    @APIResponse(responseCode = "422", description = "Usuario desconocido (unknown_user): debe haber ingresado al menos una vez.",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "addGroupUser", summary = "Agrega un usuario a un grupo (permiso xhandler.change_group)")
    @POST
    @Path("/{groupId}/users")
    @Transactional
    public Response addUser(@PathParam("groupId") UUID groupId, @Valid GroupUserRequestRepresentation request) {
        iam.require(Permission.CHANGE_GROUP);
        return Response.status(201).entity(toRepresentation(groupManager.addUser(groupId, request.username()))).build();
    }

    @APIResponse(responseCode = "204", description = "Usuario quitado del grupo.")
    @Operation(operationId = "removeGroupUser", summary = "Quita un usuario de un grupo (permiso xhandler.change_group)")
    @DELETE
    @Path("/{groupId}/users/{userId}")
    @Transactional
    public Response removeUser(@PathParam("groupId") UUID groupId, @PathParam("userId") UUID userId) {
        iam.require(Permission.CHANGE_GROUP);
        groupManager.removeUser(groupId, userId);
        return Response.noContent().build();
    }

    @Operation(operationId = "listGroupRoles", summary = "Roles asignados a un grupo (permiso xhandler.manage_roles_group)")
    @GET
    @Path("/{groupId}/roles")
    @Transactional
    public PageRepresentation<RoleAssignmentRepresentation> listRoles(@PathParam("groupId") UUID groupId,
            @Parameter(description = "Parte del nombre del rol.") @QueryParam("role") String role,
            @Parameter(description = "Nombre del dominio; vacío: solo las asignaciones globales.") @QueryParam("domain") String domain,
            @QueryParam("limit") Integer limit, @QueryParam("offset") Integer offset) {
        int size = PageRepresentation.limit(limit);
        int from = PageRepresentation.offset(offset);
        return PageRepresentation.of(assignments.list(Principal.GROUP, groupId, role, domain, from, size),
                assignments.count(Principal.GROUP, groupId, role, domain), size, from);
    }

    @APIResponse(responseCode = "201", description = "Rol asignado.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = RoleAssignmentRepresentation.class)))
    @APIResponse(responseCode = "403", description = "Sin permiso, o el rol tiene permisos que usted no tiene (permission_escalation).",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @APIResponse(responseCode = "409", description = "El grupo ya tiene el rol ahí (role_assigned).",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @APIResponse(responseCode = "422", description = "Rol desconocido (unknown_role).",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "addGroupRole",
            summary = "Asigna un rol a un grupo, en un dominio o global (xhandler.manage_roles_group, o xhandler.manage_roles_domain en el dominio)")
    @POST
    @Path("/{groupId}/roles")
    @Transactional
    public Response addRole(@PathParam("groupId") UUID groupId, @Valid RoleAssignmentRequestRepresentation request) {
        return Response.status(201).entity(assignments.assign(Principal.GROUP, groupId, request.role(), request.domain())).build();
    }

    @APIResponse(responseCode = "204", description = "Asignación eliminada.")
    @Operation(operationId = "removeGroupRole", summary = "Quita un rol asignado a un grupo")
    @DELETE
    @Path("/{groupId}/roles/{assignmentId}")
    @Transactional
    public Response removeRole(@PathParam("groupId") UUID groupId, @PathParam("assignmentId") UUID assignmentId) {
        assignments.unassign(Principal.GROUP, groupId, assignmentId);
        return Response.noContent().build();
    }

    static GroupRepresentation toRepresentation(GroupModel g, GroupProvider.GroupCounts counts) {
        return new GroupRepresentation(g.id(), g.name(), g.createdAt(), counts == null ? null : counts.users(),
                counts == null ? null : counts.roles());
    }

    /** One group with its counts; lists leave them out (PageRepresentation). */
    private GroupRepresentation detail(GroupModel g) {
        return toRepresentation(g, groups.getGroupCounts(g.id()));
    }

    static GroupUserRepresentation toRepresentation(UserModel u) {
        return new GroupUserRepresentation(u.id(), u.username(), u.email());
    }
}
