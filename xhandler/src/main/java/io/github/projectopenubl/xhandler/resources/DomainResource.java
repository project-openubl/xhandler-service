package io.github.projectopenubl.xhandler.resources;

import io.github.projectopenubl.xhandler.models.utils.RepresentationToModel;
import io.github.projectopenubl.xhandler.models.utils.ModelToRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.UpdateDomainRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.DomainSummaryRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.DomainRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.CreateDomainRepresentation;
import io.github.projectopenubl.xhandler.models.DomainProvider;
import io.github.projectopenubl.xhandler.models.DomainModel;
import io.github.projectopenubl.xhandler.security.Actor;
import io.github.projectopenubl.xhandler.security.CurrentActor;
import io.github.projectopenubl.xhandler.security.LockedRole;
import io.github.projectopenubl.xhandler.security.Permission;
import io.github.projectopenubl.xhandler.managers.RoleAssignmentManager;
import io.github.projectopenubl.xhandler.security.DomainAccess;
import io.github.projectopenubl.xhandler.security.DomainScope;

import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import io.github.projectopenubl.xhandler.utils.Ids;
import io.github.projectopenubl.xhandler.managers.AuditManager;
import io.github.projectopenubl.xhandler.models.MembershipProvider;
import io.github.projectopenubl.xhandler.utils.Constraints;
import jakarta.persistence.PersistenceException;
import jakarta.transaction.Transactional;
import jakarta.validation.Valid;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.core.Response;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;

/** Domains of the caller, and self-service signup (DESIGN.md §6). */
@Path("/api/v1/domains")
public class DomainResource {

    private static final Pattern NAME = Pattern.compile("[-a-zA-Z0-9_]{1,50}");

    private final RepresentationToModel representationToModel;

    private final ModelToRepresentation modelToRepresentation;

    private final RoleAssignmentManager roleAssignments;

    private final DomainProvider domainProvider;

    private final MembershipProvider membership;
    private final CurrentActor currentActor;
    private final DomainAccess access;
    private final AuditManager auditor;

    public DomainResource(MembershipProvider membership, CurrentActor currentActor, DomainAccess access, AuditManager auditor, DomainProvider domainProvider, RoleAssignmentManager roleAssignments, ModelToRepresentation modelToRepresentation, RepresentationToModel representationToModel) {
        this.representationToModel = representationToModel;
        this.modelToRepresentation = modelToRepresentation;
        this.roleAssignments = roleAssignments;
        this.domainProvider = domainProvider;
        this.membership = membership;
        this.currentActor = currentActor;
        this.access = access;
        this.auditor = auditor;
    }

    @Operation(operationId = "listDomains")
    @GET
    @Transactional
    public List<DomainSummaryRepresentation> list() {
        Actor actor = currentActor.get();
        if (actor.userId() == null) {
            return List.of();
        }
        // A user holding only global identity permissions has no domain to show
        return membership.getDomainsOf(actor.userId()).stream()
                .map(r -> new DomainSummaryRepresentation(r.id(), r.name(), r.description(), List.copyOf(Permission.domainOnly(r.permissions()))))
                .filter(r -> !r.permissions().isEmpty())
                .toList();
    }

    /** Self-service signup: a person creates a domain and is assigned {@code xhandler.domain_owner} on it. */
    @APIResponse(responseCode = "201", description = "Dominio creado.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = DomainRepresentation.class)))
    @APIResponse(responseCode = "409", description = "Ya existe un dominio con ese nombre.",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @APIResponse(responseCode = "422", description = "Nombre de dominio inválido.",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "createDomain")
    @POST
    @Transactional
    public Response create(@Valid CreateDomainRepresentation request) {
        Actor actor = currentActor.get();
        if (!actor.isUser()) {
            throw ApiException.forbidden();
        }
        if (!actor.emailVerified()) {
            throw new ApiException(403, "email_not_verified", "Debe verificar su correo electrónico antes de crear un dominio.");
        }
        String name = checkName(request.name());
        if (membership.getDomainIdByName(name).isPresent()) {
            throw nameTaken();
        }

        UUID domainId = Ids.newId();
        access.setDomain(domainId);

        DomainModel domain = domainProvider.newDomain(domainId);
        representationToModel.updateDomain(request, domain);
        domain.setCreatedBy(actor.subject());
        domainProvider.persist(domain);
        flush();

        // The creator becomes the domain's owner (pulpcore's creation hook)
        DomainScope scope = new DomainScope(domainId, actor, LockedRole.DOMAIN_OWNER.codenames());
        auditor.record(scope, "domain.created", "domain", domainId, Map.of("name", name));
        roleAssignments.assignOwner(scope, currentActor.userId());
        return Response.status(201).entity(modelToRepresentation.toRepresentation(domain, scope.permissions())).build();
    }

    @Operation(operationId = "getDomain")
    @GET
    @Path("/{domain}")
    @Transactional
    public DomainRepresentation get(@PathParam("domain") String name) {
        DomainScope scope = access.enter(name, Permission.VIEW_DOMAIN);
        DomainModel domain = domainProvider.getDomain(scope.domainId()).orElse(null);
        if (domain == null) {
            throw ApiException.notFound();
        }
        return modelToRepresentation.toRepresentation(domain, scope.permissions());
    }

    /**
     * Renames the domain or changes its description. As in pulpcore, the name can change: the old
     * name stops resolving at once, so clients must use the new path.
     */
    @APIResponse(responseCode = "200", description = "Dominio actualizado.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = DomainRepresentation.class)))
    @APIResponse(responseCode = "409", description = "Ya existe un dominio con ese nombre.",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @APIResponse(responseCode = "422", description = "Nombre de dominio inválido.",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "updateDomain")
    @PUT
    @Path("/{domain}")
    @Transactional
    public DomainRepresentation update(@PathParam("domain") String current, @Valid UpdateDomainRepresentation request) {
        DomainScope scope = access.enter(current, Permission.CHANGE_DOMAIN);
        UUID domainId = scope.domainId();
        DomainModel domain = domainProvider.getDomainForUpdate(domainId).orElse(null);
        if (domain == null) {
            throw ApiException.notFound();
        }
        String name = checkName(request.name());
        if (!name.equals(domain.getName())) {
            if (membership.getDomainIdByName(name).filter(id -> !id.equals(domainId)).isPresent()) {
                throw nameTaken();
            }
            String previous = domain.getName();
            domain.setName(name);
            flush();
            auditor.record(scope, "domain.renamed", "domain", domainId, Map.of("from", previous, "to", name));
        }
        String description = RepresentationToModel.description(request.description());
        if (!Objects.equals(description, domain.getDescription())) {
            domain.setDescription(description);
            auditor.record(scope, "domain.updated", "domain", domainId, Map.of("field", "description"));
        }
        return modelToRepresentation.toRepresentation(domain, scope.permissions());
    }

    /** The name, or 422 if it isn't a slug of at most 50 characters (pulpcore's rule). */
    static String checkName(String name) {
        if (name == null || !NAME.matcher(name).matches()) {
            throw ApiException.invalid("invalid_request",
                    "El nombre del dominio solo puede tener letras, números, guiones y guiones bajos, hasta 50 caracteres.", null);
        }
        return name;
    }

    private void flush() {
        try {
            domainProvider.flush();
        } catch (PersistenceException e) {
            if (Constraints.violated(e).filter("domain_name_key"::equals).isPresent()) {
                throw nameTaken();
            }
            throw e;
        }
    }

    private static ApiException nameTaken() {
        return ApiException.conflict("name_taken", "Ya existe un dominio con ese nombre.");
    }
}
