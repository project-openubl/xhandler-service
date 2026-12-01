package io.github.projectopenubl.xhandler.resources;

import io.github.projectopenubl.xhandler.models.jpa.filters.ListQuery;
import java.util.List;

import io.github.projectopenubl.xhandler.managers.RoleAssignmentManager;
import io.github.projectopenubl.xhandler.managers.UserManager;
import io.github.projectopenubl.xhandler.models.RoleAssignmentProvider.Principal;
import io.github.projectopenubl.xhandler.representations.idm.PageRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.RoleAssignmentRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.RoleAssignmentRequestRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.UserRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.UserUpdateRepresentation;
import io.github.projectopenubl.xhandler.security.CurrentActor;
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
    private final CurrentActor currentActor;

    public UserResource(UserManager users, RoleAssignmentManager assignments, CurrentActor currentActor) {
        this.users = users;
        this.assignments = assignments;
        this.currentActor = currentActor;
    }

    @Operation(operationId = "listUsers", summary = "Lista los usuarios (solo superusuario)")
    @GET
    @Transactional
    public PageRepresentation<UserRepresentation> list(
            // pulpcore's UserFilter: username, first_name, last_name and email with exact, iexact, in, contains, icontains
            @QueryParam("username") String username,
            @QueryParam("username__iexact") String usernameIexact,
            @QueryParam("username__in") String usernameIn,
            @QueryParam("username__contains") String usernameContains,
            @QueryParam("username__icontains") String usernameIcontains,
            @QueryParam("first_name") String firstName,
            @QueryParam("first_name__iexact") String firstNameIexact,
            @QueryParam("first_name__in") String firstNameIn,
            @QueryParam("first_name__contains") String firstNameContains,
            @QueryParam("first_name__icontains") String firstNameIcontains,
            @QueryParam("last_name") String lastName,
            @QueryParam("last_name__iexact") String lastNameIexact,
            @QueryParam("last_name__in") String lastNameIn,
            @QueryParam("last_name__contains") String lastNameContains,
            @QueryParam("last_name__icontains") String lastNameIcontains,
            @QueryParam("email") String email,
            @QueryParam("email__iexact") String emailIexact,
            @QueryParam("email__in") String emailIn,
            @QueryParam("email__contains") String emailContains,
            @QueryParam("email__icontains") String emailIcontains,
            @QueryParam("is_active") Boolean active,
            @QueryParam("xh_id__in") String ids, @QueryParam("prn__in") String prns, @QueryParam("xh_href__in") String hrefs,
            @QueryParam("q") String q, @QueryParam("ordering") String ordering,
            @QueryParam("limit") Integer limit, @QueryParam("offset") Integer offset) {
        ListQuery query = BaseFilters.with(BaseFilters.own("username", username, "username__iexact", usernameIexact, "username__in", usernameIn, "username__contains", usernameContains, "username__icontains", usernameIcontains, "first_name", firstName, "first_name__iexact", firstNameIexact, "first_name__in", firstNameIn, "first_name__contains", firstNameContains, "first_name__icontains", firstNameIcontains, "last_name", lastName, "last_name__iexact", lastNameIexact, "last_name__in", lastNameIn, "last_name__contains", lastNameContains, "last_name__icontains", lastNameIcontains, "email", email, "email__iexact", emailIexact, "email__in", emailIn, "email__contains", emailContains, "email__icontains", emailIcontains, "is_active", active),
                ids, prns, hrefs, q, ordering);
        int size = PageRepresentation.limit(limit);
        int from = PageRepresentation.offset(offset);
        return PageRepresentation.of(users.list(null, null, null, query, from, size), users.count(null, null, null, query), size, from);
    }

    @Operation(operationId = "getUser", summary = "Un usuario con sus grupos (solo superusuario)")
    @GET
    @Path("/{userId}")
    @Transactional
    public UserRepresentation get(@PathParam("userId") UUID userId) {
        return users.get(userId);
    }

    @APIResponse(responseCode = "200", description = "Usuario actualizado.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = UserRepresentation.class)))
    @APIResponse(responseCode = "409", description = "Nadie puede desactivarse a sí mismo (cannot_deactivate_self).",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "updateUser", summary = "Activa o desactiva un usuario (solo superusuario)")
    @PATCH
    @Path("/{userId}")
    @Transactional
    public UserRepresentation update(@PathParam("userId") UUID userId, @Valid UserUpdateRepresentation request) {
        return users.setActive(userId, request.isActive(), currentActor.userId());
    }

    @Operation(operationId = "listUserRoles", summary = "Roles asignados (UserRole/GroupRole de pulpcore; solo superusuario)")
    @GET
    @Path("/{userId}/roles")
    @Transactional
    public PageRepresentation<RoleAssignmentRepresentation> listRoles(@PathParam("userId") UUID principalId,
            @QueryParam("role") String role, @QueryParam("role__in") String roleIn, @QueryParam("role__contains") String roleContains,
            @QueryParam("role__icontains") String roleIcontains, @QueryParam("role__startswith") String roleStartswith,
            @Parameter(description = "href del objeto, o `null`: las asignaciones sin objeto.") @QueryParam("content_object") String contentObject,
            @Parameter(description = "href del dominio, o `null`: las asignaciones sin dominio.") @QueryParam("domain") String domain,
            @QueryParam("xh_id__in") String xhIds, @QueryParam("ordering") String ordering, @QueryParam("limit") Integer limit,
            @QueryParam("offset") Integer offset) {
        List<RoleAssignmentRepresentation> all = assignments.list(Principal.USER, principalId, new RoleAssignmentManager.Filter(role,
                roleIn == null ? null : List.of(roleIn.split(",")), roleContains, roleIcontains, roleStartswith, contentObject, domain, ordering,
                xhIds == null ? null : io.github.projectopenubl.xhandler.models.jpa.filters.Filters.uuids(xhIds, "xh_id__in")));
        int size = PageRepresentation.limit(limit);
        int from = PageRepresentation.offset(offset);
        return PageRepresentation.of(all.subList(Math.min(from, all.size()), Math.min(from + size, all.size())), all.size(), size, from);
    }

    @Operation(operationId = "getUserRole", summary = "Una asignación de rol (solo superusuario)")
    @GET
    @Path("/{userId}/roles/{assignmentId}")
    @Transactional
    public RoleAssignmentRepresentation getRole(@PathParam("userId") UUID principalId, @PathParam("assignmentId") UUID assignmentId) {
        return assignments.get(Principal.USER, principalId, assignmentId);
    }

    @APIResponse(responseCode = "201", description = "Rol asignado.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = RoleAssignmentRepresentation.class)))
    @APIResponse(responseCode = "400", description = "Rol u objeto desconocido, dominio y objeto a la vez, un rol sin permisos sobre ese objeto o dominio, o ya asignado.",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "addUserRole", summary = "Asigna un rol: global, en un dominio o sobre un objeto (solo superusuario)")
    @POST
    @Path("/{userId}/roles")
    @Transactional
    public Response addRole(@PathParam("userId") UUID principalId, @Valid RoleAssignmentRequestRepresentation request) {
        return Response.status(201).entity(assignments.assign(Principal.USER, principalId, request)).build();
    }

    @APIResponse(responseCode = "204", description = "Asignación eliminada.")
    @Operation(operationId = "removeUserRole", summary = "Quita una asignación de rol (solo superusuario)")
    @DELETE
    @Path("/{userId}/roles/{assignmentId}")
    @Transactional
    public Response removeRole(@PathParam("userId") UUID principalId, @PathParam("assignmentId") UUID assignmentId) {
        assignments.unassign(Principal.USER, principalId, assignmentId);
        return Response.noContent().build();
    }
}
