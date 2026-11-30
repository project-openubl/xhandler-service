package io.github.projectopenubl.xhandler.resources;

import io.github.projectopenubl.xhandler.security.DomainsConfig;
import io.github.projectopenubl.xhandler.jobs.JobStore;
import io.github.projectopenubl.xhandler.models.CompanyProvider;
import io.github.projectopenubl.xhandler.models.DomainExitProvider;
import jakarta.ws.rs.DELETE;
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
    private final CompanyProvider companyProvider;
    private final DomainExitProvider exits;
    private final JobStore jobStore;
    private final DomainsConfig domains;

    /** The daily schedule's job and lock (V1 baseline): a run on request never overlaps it. */
    static final String DELETION_JOB = "domains.exit-deletion";
    static final String DELETION_LOCK = "schedule:domain-exit-deletion";

    public DomainResource(MembershipProvider membership, CurrentActor currentActor, DomainAccess access, AuditManager auditor, DomainProvider domainProvider, RoleAssignmentManager roleAssignments, ModelToRepresentation modelToRepresentation, RepresentationToModel representationToModel,
            CompanyProvider companyProvider, DomainExitProvider exits, JobStore jobStore,
            DomainsConfig domains) {
        this.domains = domains;
        this.companyProvider = companyProvider;
        this.exits = exits;
        this.jobStore = jobStore;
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
        // A user holding only global identity permissions has no domain to show; while domains
        // are disabled only the default one exists for them
        return membership.getDomainsOf(actor.userId()).stream()
                .filter(r -> domains.resolves(r.name()))
                .map(r -> new DomainSummaryRepresentation(r.id(), r.name(), r.description(), r.status(), List.copyOf(Permission.domainOnly(r.permissions()))))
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
        if (!domains.enabled()) {
            throw ApiException.conflict("domains_disabled",
                    "Los dominios están desactivados en esta instalación: todo vive en el dominio predeterminado.");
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
            if (DomainsConfig.DEFAULT.equals(domain.getName())) {
                throw defaultDomain();
            }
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

    /**
     * Deletes the domain, as pulpcore does: owners only, only once it holds nothing that must be
     * kept, i.e. no company (delete or deactivate them first; a domain whose companies hold
     * documents leaves through the exit, DESIGN.md §13), and asynchronously. The domain row is
     * locked while checking, and creating a company share-locks it, so none appears in between.
     * The domain becomes {@code deleting} and a platform job ({@code domains.exit-deletion}, which
     * the daily schedule also runs) deletes its files and rows. A deleting domain grants no
     * permission (its pages are 404s at once); only its members' list still shows it, marked.
     */
    @APIResponse(responseCode = "202", description = "El dominio se está eliminando; lo borra un trabajo.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = DomainRepresentation.class)))
    @APIResponse(responseCode = "409", description = "El dominio aún tiene empresas o comprobantes, o lo retiene la plataforma.",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "deleteDomain")
    @DELETE
    @Path("/{domain}")
    @Transactional
    public Response delete(@PathParam("domain") String name) {
        DomainScope scope = access.enter(name, Permission.DELETE_DOMAIN);
        UUID domainId = scope.domainId();
        DomainModel domain = domainProvider.getDomainForUpdate(domainId).orElseThrow(ApiException::notFound);
        checkDeletable(domain);
        exits.markForDeletion(domainId);
        // A platform job: a job of the domain would be among the rows it deletes
        jobStore.enqueuePlatform(DELETION_JOB, 2, Map.of("trigger", "request"), List.of(DELETION_LOCK));
        jobStore.notifyWakeup();
        auditor.record(scope, "domain.deleted", "domain", domainId, Map.of("name", domain.getName()));
        domainProvider.refresh(domain);
        return Response.accepted(modelToRepresentation.toRepresentation(domain, scope.permissions())).build();
    }

    private void checkDeletable(DomainModel domain) {
        if (DomainsConfig.DEFAULT.equals(domain.getName())) {
            throw defaultDomain();
        }
        if (!"active".equals(domain.getStatus())) {
            throw ApiException.conflict("not_active", "El dominio no está activo.");
        }
        if (domain.isAuditHold() || domain.isArchivePlan()) {
            throw ApiException.conflict("domain_retained",
                    "La plataforma retiene este dominio (auditoría tributaria o plan de archivo): no se puede eliminar.");
        }
        if (!companyProvider.getCompanies(0, 1).isEmpty()) {
            throw ApiException.conflict("domain_has_companies",
                    "El dominio aún tiene empresas: elimínelas primero. Si alguna tiene comprobantes, el dominio sale de la plataforma"
                            + " con la salida del dominio (en Exportaciones).");
        }
        if (exits.hasTaxRecords()) {
            throw ApiException.conflict("domain_has_documents",
                    "El dominio tiene comprobantes o recepciones que deben conservarse: use la salida del dominio (en Exportaciones).");
        }
        if (exits.hasPendingExport()) {
            throw ApiException.conflict("export_in_progress", "Hay una exportación en curso. Espere a que termine.");
        }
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

    /** pulpcore's "Default domain can not be updated/deleted." */
    private static ApiException defaultDomain() {
        return ApiException.conflict("default_domain", "El dominio predeterminado no se puede renombrar ni eliminar.");
    }

    private static ApiException nameTaken() {
        return ApiException.conflict("name_taken", "Ya existe un dominio con ese nombre.");
    }
}
