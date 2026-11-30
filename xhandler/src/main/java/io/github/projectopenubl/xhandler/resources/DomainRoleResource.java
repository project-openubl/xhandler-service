package io.github.projectopenubl.xhandler.resources;

import io.github.projectopenubl.xhandler.managers.RoleAssignmentManager;
import io.github.projectopenubl.xhandler.representations.idm.DomainRoleRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.DomainRoleRequestRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.MyPermissionsRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.PrincipalsRepresentation;
import io.github.projectopenubl.xhandler.security.DomainAccess;
import io.github.projectopenubl.xhandler.security.DomainScope;
import io.github.projectopenubl.xhandler.security.Permission;
import jakarta.transaction.Transactional;
import jakarta.validation.Valid;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.QueryParam;
import java.util.List;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;

/**
 * Roles on one domain, as pulpcore's {@code RolesMixin} on a domain object: who has which role here,
 * giving and taking roles, and the caller's own permissions (DESIGN.md §6).
 */
@Path("/api/v1/domains/{domain}")
public class DomainRoleResource {

    private final DomainAccess access;
    private final RoleAssignmentManager assignments;

    public DomainRoleResource(DomainAccess access, RoleAssignmentManager assignments) {
        this.access = access;
        this.assignments = assignments;
    }

    @Operation(operationId = "listDomainRoles", summary = "Roles asignados en el dominio y a quién (xhandler.manage_roles_domain)")
    @GET
    @Path("/roles")
    @Transactional
    public List<DomainRoleRepresentation> listRoles(@PathParam("domain") String domain) {
        return assignments.listDomainRoles(access.enter(domain, Permission.MANAGE_ROLES_DOMAIN));
    }

    @APIResponse(responseCode = "200", description = "El rol con sus usuarios y grupos en el dominio.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = DomainRoleRepresentation.class)))
    @APIResponse(responseCode = "403", description = "Sin permiso, o el rol tiene permisos que usted no tiene en el dominio (permission_escalation).",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @APIResponse(responseCode = "422", description = "Rol, usuario o grupo desconocido (unknown_role, unknown_user, unknown_group).",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "addDomainRole", summary = "Da un rol en el dominio a usuarios y grupos (xhandler.manage_roles_domain)")
    @POST
    @Path("/roles/add")
    @Transactional
    public DomainRoleRepresentation addRole(@PathParam("domain") String domain, @Valid DomainRoleRequestRepresentation request) {
        return assignments.addDomainRole(access.enter(domain, Permission.MANAGE_ROLES_DOMAIN), request);
    }

    @APIResponse(responseCode = "200", description = "El rol con sus usuarios y grupos en el dominio.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = DomainRoleRepresentation.class)))
    @APIResponse(responseCode = "403", description = "Sin permiso, o el rol tiene permisos que usted no tiene en el dominio (permission_escalation).",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @APIResponse(responseCode = "409", description = "Dejaría al dominio sin propietario directo (last_owner).",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @APIResponse(responseCode = "422", description = "Rol, usuario o grupo desconocido (unknown_role, unknown_user, unknown_group).",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "removeDomainRole", summary = "Quita un rol en el dominio a usuarios y grupos (xhandler.manage_roles_domain)")
    @POST
    @Path("/roles/remove")
    @Transactional
    public DomainRoleRepresentation removeRole(@PathParam("domain") String domain, @Valid DomainRoleRequestRepresentation request) {
        return assignments.removeDomainRole(access.enter(domain, Permission.MANAGE_ROLES_DOMAIN), request);
    }

    @Operation(operationId = "getMyDomainPermissions", summary = "Los permisos del usuario en el dominio")
    @GET
    @Path("/my_permissions")
    @Transactional
    public MyPermissionsRepresentation myPermissions(@PathParam("domain") String domain) {
        DomainScope scope = access.open(access.idOf(domain));
        return new MyPermissionsRepresentation(scope.permissions().stream().sorted().toList());
    }

    @Operation(operationId = "findDomainPrincipals",
            summary = "Busca usuarios (por nombre de usuario o correo) y grupos (por nombre) con coincidencia exacta (xhandler.manage_roles_domain)")
    @GET
    @Path("/principals")
    @Transactional
    public PrincipalsRepresentation principals(@PathParam("domain") String domain,
            @Parameter(description = "Nombre de usuario, correo o nombre de grupo exactos.") @QueryParam("q") String q) {
        access.enter(domain, Permission.MANAGE_ROLES_DOMAIN);
        return assignments.findPrincipals(q);
    }
}
