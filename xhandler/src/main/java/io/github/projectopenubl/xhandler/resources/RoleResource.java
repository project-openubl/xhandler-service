package io.github.projectopenubl.xhandler.resources;

import io.github.projectopenubl.xhandler.models.jpa.filters.ListQuery;
import io.github.projectopenubl.xhandler.managers.RoleManager;
import io.github.projectopenubl.xhandler.models.RoleProvider;
import io.github.projectopenubl.xhandler.representations.idm.PageRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.RoleRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.RoleRequestRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.RoleUpdateRepresentation;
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
import java.util.List;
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

    public RoleResource(RoleManager roleManager, RoleProvider roles) {
        this.roleManager = roleManager;
        this.roles = roles;
    }

    @Operation(operationId = "listRoles", summary = "Lista los roles (solo superusuario)")
    @GET
    @Transactional
    public PageRepresentation<RoleRepresentation> list(
            // pulpcore's RoleFilter: name (NAME_FILTER_OPTIONS), description, locked, for_object_type, contains_permission
            @QueryParam("name") String name,
            @QueryParam("name__iexact") String nameIexact,
            @QueryParam("name__in") String nameIn,
            @QueryParam("name__contains") String nameContains,
            @QueryParam("name__icontains") String nameIcontains,
            @QueryParam("name__startswith") String nameStartswith,
            @QueryParam("name__istartswith") String nameIstartswith,
            @QueryParam("name__regex") String nameRegex,
            @QueryParam("name__iregex") String nameIregex,
            @QueryParam("description") String description,
            @QueryParam("description__iexact") String descriptionIexact,
            @QueryParam("description__icontains") String descriptionIcontains,
            @QueryParam("description__contains") String descriptionContains,
            @QueryParam("locked") Boolean locked,
            @Parameter(description = "Roles cuyos permisos son todos sobre ese tipo de objeto (href de su lista o de un objeto, o el tipo).")
            @QueryParam("for_object_type") String forObjectType,
            @Parameter(description = "Roles con alguno de estos permisos (se repite).") @QueryParam("contains_permission") List<String> containsPermission,
            @QueryParam("xh_id__in") String ids, @QueryParam("prn__in") String prns, @QueryParam("xh_href__in") String hrefs,
            @QueryParam("q") String q, @QueryParam("ordering") String ordering,
            @QueryParam("limit") Integer limit, @QueryParam("offset") Integer offset) {
        ListQuery query = BaseFilters.with(BaseFilters.own("name", name, "name__iexact", nameIexact, "name__in", nameIn, "name__contains", nameContains, "name__icontains", nameIcontains, "name__startswith", nameStartswith, "name__istartswith", nameIstartswith, "name__regex", nameRegex, "name__iregex", nameIregex, "description", description, "description__iexact", descriptionIexact, "description__icontains", descriptionIcontains, "description__contains", descriptionContains, "locked", locked,
                "for_object_type", forObjectType,
                "contains_permission", containsPermission == null || containsPermission.isEmpty() ? null : String.join(",", containsPermission)),
                ids, prns, hrefs, q, ordering);
        int size = PageRepresentation.limit(limit);
        int from = PageRepresentation.offset(offset);
        return PageRepresentation.of(roles.getRoles(null, null, query, from, size).stream().map(RoleManager::toRepresentation).toList(),
                roles.countRoles(null, null, query), size, from);
    }

    @APIResponse(responseCode = "201", description = "Rol creado.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = RoleRepresentation.class)))
    @APIResponse(responseCode = "400", description = "Permiso desconocido, nombre inválido o ya usado por otro rol (errores por campo).",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "createRole", summary = "Crea un rol (solo superusuario)")
    @POST
    @Transactional
    public Response create(@Valid RoleRequestRepresentation request) {
        return Response.status(201).entity(RoleManager.toRepresentation(roleManager.create(request))).build();
    }

    @Operation(operationId = "getRole", summary = "Un rol (solo superusuario)")
    @GET
    @Path("/{roleId}")
    @Transactional
    public RoleRepresentation get(@PathParam("roleId") UUID roleId) {
        return RoleManager.toRepresentation(roleManager.getRole(roleId));
    }

    @APIResponse(responseCode = "200", description = "Rol actualizado.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = RoleRepresentation.class)))
    @APIResponse(responseCode = "403", description = "No es superusuario, o el rol está bloqueado.",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @APIResponse(responseCode = "400", description = "Permiso desconocido, nombre inválido o ya usado por otro rol (errores por campo).",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "updateRole", summary = "Cambia un rol no bloqueado (solo superusuario)")
    @PATCH
    @Path("/{roleId}")
    @Transactional
    public RoleRepresentation update(@PathParam("roleId") UUID roleId, @Valid RoleUpdateRepresentation request) {
        return RoleManager.toRepresentation(roleManager.update(roleId, request));
    }

    @APIResponse(responseCode = "204", description = "Rol eliminado, con sus asignaciones.")
    @APIResponse(responseCode = "403", description = "No es superusuario, o el rol está bloqueado.",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "deleteRole", summary = "Elimina un rol no bloqueado (solo superusuario)")
    @DELETE
    @Path("/{roleId}")
    @Transactional
    public Response delete(@PathParam("roleId") UUID roleId) {
        roleManager.delete(roleId);
        return Response.noContent().build();
    }
}
