package io.github.projectopenubl.xhandler.resources;

import io.github.projectopenubl.xhandler.managers.ObjectRolesManager;
import io.github.projectopenubl.xhandler.representations.idm.NestedRoleRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.ObjectRolesRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.MyPermissionsRepresentation;
import io.github.projectopenubl.xhandler.models.jpa.filters.ListQuery;
import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;

import io.github.projectopenubl.xhandler.security.policy.CreationHooks;

import io.github.projectopenubl.xhandler.security.Permission.Model;

import io.github.projectopenubl.xhandler.security.Permission;

import io.github.projectopenubl.xhandler.security.Rbac;

import java.util.List;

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
import jakarta.transaction.Transactional;
import jakarta.validation.Valid;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.PUT;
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
    private final Rbac rbac;
    private final CreationHooks creationHooks;
    private final ObjectRolesManager objectRoles;

    public GroupResource(GroupManager groupManager, GroupProvider groups, RoleAssignmentManager assignments, Rbac rbac,
            CreationHooks creationHooks, ObjectRolesManager objectRoles) {
        this.objectRoles = objectRoles;
        this.rbac = rbac;
        this.creationHooks = creationHooks;
        this.groupManager = groupManager;
        this.groups = groups;
        this.assignments = assignments;
    }

    @Operation(operationId = "listGroups", summary = "Lista los grupos (permiso xhandler.view_group)")
    @GET
    @Transactional
    public PageRepresentation<GroupRepresentation> list(
            // pulpcore's GroupFilter: name with exact, iexact, in, contains, icontains
            @QueryParam("name") String name,
            @QueryParam("name__iexact") String nameIexact,
            @QueryParam("name__in") String nameIn,
            @QueryParam("name__contains") String nameContains,
            @QueryParam("name__icontains") String nameIcontains,
            @QueryParam("xh_id__in") String ids, @QueryParam("prn__in") String prns, @QueryParam("xh_href__in") String hrefs,
            @QueryParam("q") String q, @QueryParam("ordering") String ordering,
            @QueryParam("limit") Integer limit, @QueryParam("offset") Integer offset) {
        ListQuery query = BaseFilters.with(BaseFilters.own("name", name, "name__iexact", nameIexact, "name__in", nameIn, "name__contains", nameContains, "name__icontains", nameIcontains), ids, prns, hrefs, q, ordering);
        String nameFilter = null;
        int size = PageRepresentation.limit(limit);
        int from = PageRepresentation.offset(offset);
        // pulp's queryset scoping: every group with view_group on the model, else those with it on the object
        Rbac.Scope visible = rbac.scope(Permission.VIEW_GROUP, null);
        if (!visible.all()) {
            List<GroupModel> mine = groups.getGroups(nameFilter, query, 0, Integer.MAX_VALUE).stream().filter(g -> visible.allows(g.id())).toList();
            return PageRepresentation.of(mine.subList(Math.min(from, mine.size()), Math.min(from + size, mine.size())).stream()
                    .map(g -> toRepresentation(g, null)).toList(), mine.size(), size, from);
        }
        return PageRepresentation.of(groups.getGroups(nameFilter, query, from, size).stream().map(g -> toRepresentation(g, null)).toList(), groups.countGroups(nameFilter, query),
                size, from);
    }

    @APIResponse(responseCode = "201", description = "Grupo creado.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = GroupRepresentation.class)))
    @APIResponse(responseCode = "400", description = "Nombre inválido o ya usado por otro grupo (error en el campo name).",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "createGroup", summary = "Crea un grupo (permiso xhandler.add_group)")
    @POST
    @Transactional
    public Response create(@Valid GroupRequestRepresentation request) {
        GroupModel group = groupManager.create(request.name());
        creationHooks.afterCreate("groups", Model.GROUP, group.id());
        return Response.status(201).entity(detail(group)).build();
    }

    @Operation(operationId = "getGroup", summary = "Un grupo (permiso xhandler.view_group)")
    @GET
    @Path("/{groupId}")
    @Transactional
    public GroupRepresentation get(@PathParam("groupId") UUID groupId) {
        GroupModel group = groupManager.getGroup(groupId);
        if (!rbac.scope(Permission.VIEW_GROUP, null).allows(groupId)) {
            throw ApiException.notFound();
        }
        return detail(group);
    }

    @APIResponse(responseCode = "200", description = "Grupo renombrado.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = GroupRepresentation.class)))
    @APIResponse(responseCode = "400", description = "Nombre inválido o ya usado por otro grupo (error en el campo name).",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "updateGroup", summary = "Renombra un grupo (permiso xhandler.change_group)")
    @PATCH
    @Path("/{groupId}")
    @Transactional
    public GroupRepresentation update(@PathParam("groupId") UUID groupId, @Valid GroupRequestRepresentation request) {
        return detail(groupManager.rename(groupId, request.name()));
    }

    /** pulpcore's GroupViewSet update (PUT): the whole group, which is its name. */
    @APIResponse(responseCode = "200", description = "Grupo reemplazado.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = GroupRepresentation.class)))
    @APIResponse(responseCode = "400", description = "Nombre inválido o ya usado por otro grupo (error en el campo name).",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "replaceGroup", summary = "Reemplaza un grupo (permiso xhandler.change_group)")
    @PUT
    @Path("/{groupId}")
    @Transactional
    public GroupRepresentation replace(@PathParam("groupId") UUID groupId, @Valid GroupRequestRepresentation request) {
        return detail(groupManager.rename(groupId, request.name()));
    }

    @APIResponse(responseCode = "204", description = "Grupo eliminado, con sus asignaciones de roles.")
    @Operation(operationId = "deleteGroup", summary = "Elimina un grupo (permiso xhandler.delete_group)")
    @DELETE
    @Path("/{groupId}")
    @Transactional
    public Response delete(@PathParam("groupId") UUID groupId) {
        groupManager.delete(groupId);
        return Response.noContent().build();
    }

    @Operation(operationId = "listGroupUsers", summary = "Usuarios de un grupo (permiso xhandler.view_group)")
    @GET
    @Path("/{groupId}/users")
    @Transactional
    public PageRepresentation<GroupUserRepresentation> listUsers(@PathParam("groupId") UUID groupId,
            @QueryParam("username") String username, @QueryParam("username__icontains") String usernameIcontains,
            @QueryParam("xh_id__in") String ids, @QueryParam("prn__in") String prns, @QueryParam("xh_href__in") String hrefs,
            @QueryParam("q") String q, @QueryParam("ordering") String ordering,
            @QueryParam("limit") Integer limit, @QueryParam("offset") Integer offset) {
        groupManager.getGroup(groupId);
        ListQuery query = BaseFilters.with(BaseFilters.own("username", username, "username__icontains", usernameIcontains),
                ids, prns, hrefs, q, ordering);
        int size = PageRepresentation.limit(limit);
        int from = PageRepresentation.offset(offset);
        return PageRepresentation.of(groups.getGroupUsers(groupId, query, from, size).stream().map(GroupResource::toRepresentation).toList(),
                groups.countGroupUsers(groupId, query), size, from);
    }

    @APIResponse(responseCode = "201", description = "Usuario agregado al grupo (o ya estaba).",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = GroupUserRepresentation.class)))
    @APIResponse(responseCode = "400", description = "Usuario desconocido (unknown_user): debe haber ingresado al menos una vez.",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "addGroupUser", summary = "Agrega un usuario a un grupo (permiso xhandler.change_group)")
    @POST
    @Path("/{groupId}/users")
    @Transactional
    public Response addUser(@PathParam("groupId") UUID groupId, @Valid GroupUserRequestRepresentation request) {
        return Response.status(201).entity(toRepresentation(groupManager.addUser(groupId, request.username()))).build();
    }

    @APIResponse(responseCode = "204", description = "Usuario quitado del grupo.")
    @Operation(operationId = "removeGroupUser", summary = "Quita un usuario de un grupo (permiso xhandler.change_group)")
    @DELETE
    @Path("/{groupId}/users/{userId}")
    @Transactional
    public Response removeUser(@PathParam("groupId") UUID groupId, @PathParam("userId") UUID userId) {
        groupManager.removeUser(groupId, userId);
        return Response.noContent().build();
    }

    @Operation(operationId = "listGroupRoles", summary = "Roles asignados (UserRole/GroupRole de pulpcore; solo superusuario)")
    @GET
    @Path("/{groupId}/roles")
    @Transactional
    public PageRepresentation<RoleAssignmentRepresentation> listRoles(@PathParam("groupId") UUID principalId,
            @QueryParam("role") String role, @QueryParam("role__in") String roleIn, @QueryParam("role__contains") String roleContains,
            @QueryParam("role__icontains") String roleIcontains, @QueryParam("role__startswith") String roleStartswith,
            @Parameter(description = "href del objeto, o `null`: las asignaciones sin objeto.") @QueryParam("content_object") String contentObject,
            @Parameter(description = "href del dominio, o `null`: las asignaciones sin dominio.") @QueryParam("domain") String domain,
            @QueryParam("xh_id__in") String xhIds, @QueryParam("ordering") String ordering, @QueryParam("limit") Integer limit,
            @QueryParam("offset") Integer offset) {
        List<RoleAssignmentRepresentation> all = assignments.list(Principal.GROUP, principalId, new RoleAssignmentManager.Filter(role,
                roleIn == null ? null : List.of(roleIn.split(",")), roleContains, roleIcontains, roleStartswith, contentObject, domain, ordering,
                xhIds == null ? null : io.github.projectopenubl.xhandler.models.jpa.filters.Filters.uuids(xhIds, "xh_id__in")));
        int size = PageRepresentation.limit(limit);
        int from = PageRepresentation.offset(offset);
        return PageRepresentation.of(all.subList(Math.min(from, all.size()), Math.min(from + size, all.size())), all.size(), size, from);
    }

    @Operation(operationId = "getGroupRole", summary = "Una asignación de rol (solo superusuario)")
    @GET
    @Path("/{groupId}/roles/{assignmentId}")
    @Transactional
    public RoleAssignmentRepresentation getRole(@PathParam("groupId") UUID principalId, @PathParam("assignmentId") UUID assignmentId) {
        return assignments.get(Principal.GROUP, principalId, assignmentId);
    }

    @APIResponse(responseCode = "201", description = "Rol asignado.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = RoleAssignmentRepresentation.class)))
    @APIResponse(responseCode = "400", description = "Rol u objeto desconocido, dominio y objeto a la vez, un rol sin permisos sobre ese objeto o dominio, o ya asignado.",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "addGroupRole", summary = "Asigna un rol: global, en un dominio o sobre un objeto (solo superusuario)")
    @POST
    @Path("/{groupId}/roles")
    @Transactional
    public Response addRole(@PathParam("groupId") UUID principalId, @Valid RoleAssignmentRequestRepresentation request) {
        return Response.status(201).entity(assignments.assign(Principal.GROUP, principalId, request)).build();
    }

    @APIResponse(responseCode = "204", description = "Asignación eliminada.")
    @Operation(operationId = "removeGroupRole", summary = "Quita una asignación de rol (solo superusuario)")
    @DELETE
    @Path("/{groupId}/roles/{assignmentId}")
    @Transactional
    public Response removeRole(@PathParam("groupId") UUID principalId, @PathParam("assignmentId") UUID assignmentId) {
        assignments.unassign(Principal.GROUP, principalId, assignmentId);
        return Response.noContent().build();
    }

    static GroupRepresentation toRepresentation(GroupModel g, GroupProvider.GroupCounts counts) {
        return new GroupRepresentation(ApiPaths.groupHref(g.id()), io.github.projectopenubl.xhandler.utils.Prn.group(g.id()), g.id(), g.name(),
                g.createdAt(), counts == null ? null : counts.users(),
                counts == null ? null : counts.roles());
    }

    /** One group with its counts; lists leave them out (PageRepresentation). */
    // pulpcore's RolesMixin: who holds which role on this object

    @Operation(operationId = "groupListRoles")
    @GET
    @Path("/{groupId}/list_roles")
    @Transactional
    public ObjectRolesRepresentation listObjectRoles(@PathParam("groupId") UUID groupId) {
        groupManager.getGroup(groupId);
        return objectRoles.list(Model.GROUP, groupId);
    }

    @APIResponse(responseCode = "201", description = "Rol asignado sobre el objeto (el cuerpo recibido).",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = NestedRoleRepresentation.class)))
    @APIResponse(responseCode = "400", description = "Rol, usuario o grupo desconocido, rol sin permisos sobre este tipo, o ya asignado.",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "groupAddRole")
    @POST
    @Path("/{groupId}/add_role")
    @Transactional
    public Response addObjectRole(@PathParam("groupId") UUID groupId, NestedRoleRepresentation request) {
        groupManager.getGroup(groupId);
        return Response.status(201).entity(objectRoles.add(Model.GROUP, groupId, request)).build();
    }

    @APIResponse(responseCode = "201", description = "Rol quitado del objeto (el cuerpo recibido).",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = NestedRoleRepresentation.class)))
    @APIResponse(responseCode = "400", description = "Rol, usuario o grupo desconocido, o no asignado.",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "groupRemoveRole")
    @POST
    @Path("/{groupId}/remove_role")
    @Transactional
    public Response removeObjectRole(@PathParam("groupId") UUID groupId, NestedRoleRepresentation request) {
        groupManager.getGroup(groupId);
        return Response.status(201).entity(objectRoles.remove(Model.GROUP, groupId, request)).build();
    }

    /** pulp's {@code my_permissions}: the caller's object-level permissions on the group. */
    @Operation(operationId = "getMyGroupPermissions")
    @GET
    @Path("/{groupId}/my_permissions")
    @Transactional
    public MyPermissionsRepresentation myPermissions(@PathParam("groupId") UUID groupId) {
        groupManager.getGroup(groupId);
        return new MyPermissionsRepresentation(List.copyOf(rbac.objectPermissions(Model.GROUP, groupId)));
    }

    private GroupRepresentation detail(GroupModel g) {
        return toRepresentation(g, groups.getGroupCounts(g.id()));
    }

    static GroupUserRepresentation toRepresentation(UserModel u) {
        return new GroupUserRepresentation(u.id(), u.username(), u.email());
    }
}
