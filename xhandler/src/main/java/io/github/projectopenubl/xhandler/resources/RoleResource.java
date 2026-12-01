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
            @Parameter(description = "Parte del nombre (sin distinguir mayúsculas).") @QueryParam("name") String name,
            @QueryParam("locked") Boolean locked,
            @QueryParam("xh_id__in") String ids, @QueryParam("prn__in") String prns, @QueryParam("xh_href__in") String hrefs,
            @QueryParam("q") String q, @QueryParam("ordering") String ordering,
            @QueryParam("limit") Integer limit, @QueryParam("offset") Integer offset) {
        ListQuery query = BaseFilters.of(ids, prns, hrefs, q, ordering);
        int size = PageRepresentation.limit(limit);
        int from = PageRepresentation.offset(offset);
        return PageRepresentation.of(roles.getRoles(name, locked, query, from, size).stream().map(RoleManager::toRepresentation).toList(),
                roles.countRoles(name, locked, query), size, from);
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
