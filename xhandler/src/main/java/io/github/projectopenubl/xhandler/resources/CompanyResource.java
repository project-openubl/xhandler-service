package io.github.projectopenubl.xhandler.resources;

import io.github.projectopenubl.xhandler.security.policy.CreationHooks;

import io.github.projectopenubl.xhandler.security.Permission.Model;

import io.github.projectopenubl.xhandler.security.Rbac;

import io.github.projectopenubl.xhandler.models.utils.RepresentationToModel;
import io.github.projectopenubl.xhandler.models.utils.ModelToRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.UpdateSeriesRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.SeriesRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.CreateSeriesRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.CreateCompanyRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.CompanyRepresentation;
import io.github.projectopenubl.xhandler.managers.CompanyManager;
import io.github.projectopenubl.xhandler.models.SeriesProvider;
import io.github.projectopenubl.xhandler.models.CompanyProvider;
import io.github.projectopenubl.xhandler.jobs.Jobs;
import io.github.projectopenubl.xhandler.jobs.handlers.CompanyDeletionJob;
import io.github.projectopenubl.xhandler.models.JobModel;
import io.github.projectopenubl.xhandler.models.DomainModel;
import io.github.projectopenubl.xhandler.models.DomainProvider;
import io.github.projectopenubl.xhandler.models.DefaultSeries;
import io.github.projectopenubl.xhandler.models.CompanyModel;
import io.github.projectopenubl.xhandler.models.SeriesModel;

import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import io.github.projectopenubl.xhandler.utils.Constraints;
import io.github.projectopenubl.xhandler.utils.Ids;
import io.github.projectopenubl.xhandler.representations.idm.PageRepresentation;
import io.github.projectopenubl.xhandler.managers.AuditManager;
import io.github.projectopenubl.xhandler.managers.IdempotencyManager;
import io.github.projectopenubl.xhandler.security.Permission;
import io.github.projectopenubl.xhandler.security.DomainAccess;
import io.github.projectopenubl.xhandler.security.DomainScope;
import jakarta.persistence.PersistenceException;
import jakarta.transaction.Transactional;
import jakarta.validation.Valid;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Response;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;

/** Companies (RUCs) of a domain and their series. */
@Path("/{domain}/api/v1/companies")
public class CompanyResource {

    private final RepresentationToModel representationToModel;

    private final ModelToRepresentation modelToRepresentation;

    private final CompanyManager companyManager;

    private final SeriesProvider seriesProvider;

    private final CompanyProvider companyProvider;

    private final Jobs jobs;

    private final DomainProvider domainProvider;







    private final DomainAccess access;
    private final AuditManager auditor;
    private final IdempotencyManager idempotency;

    private final Rbac rbac;
    private final CreationHooks creationHooks;

    public CompanyResource(
            DomainAccess access,
            AuditManager auditor,
            IdempotencyManager idempotency,
            CompanyProvider companyProvider, SeriesProvider seriesProvider, CompanyManager companyManager, ModelToRepresentation modelToRepresentation, RepresentationToModel representationToModel,
            Jobs jobs, DomainProvider domainProvider,
            Rbac rbac, CreationHooks creationHooks) {
        this.rbac = rbac;
        this.creationHooks = creationHooks;
        this.jobs = jobs;
        this.domainProvider = domainProvider;
        this.representationToModel = representationToModel;
        this.modelToRepresentation = modelToRepresentation;
        this.companyManager = companyManager;
        this.seriesProvider = seriesProvider;
        this.companyProvider = companyProvider;
        this.access = access;
        this.auditor = auditor;
        this.idempotency = idempotency;
    }

    @APIResponse(responseCode = "201", description = "Empresa creada (también la respuesta repetida de una Idempotency-Key ya usada).",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = CompanyRepresentation.class)))
    @APIResponse(responseCode = "409", description = "Idempotency-Key en proceso.",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "createCompany")
    @POST
    public Response create(@PathParam("domain") String domainName, @HeaderParam("Idempotency-Key") String idempotencyKey,
            @Valid CreateCompanyRepresentation request) {
        UUID domainId = access.idOf(domainName);
        return idempotency.create(domainId, idempotencyKey, idempotency.hash("company", domainId, request), () -> {
            DomainScope scope = access.enter(domainId);
            // Share-locks the domain: a domain deletion can't miss a new company
            domainProvider.getDomainForShare(domainId).orElseThrow(ApiException::notFound);
            CompanyModel company = companyProvider.newCompany(Ids.newId());
            company.setDomainId(domainId);
            representationToModel.updateCompany(request, company);
            // Unverified duplicates of a RUC are allowed: the RUC is claimed at verification (P3)
            companyProvider.persist(company);
            creationHooks.afterCreate("companies", Model.COMPANY, company.getId());
            for (DefaultSeries.Entry entry : DefaultSeries.ENTRIES) {
                SeriesModel series = seriesProvider.newSeries(Ids.newId());
                series.setDomainId(domainId);
                series.setCompanyId(company.getId());
                series.setSunatEnv(company.getSunatEnv());
                series.setTipoComprobante(entry.tipoComprobante());
                series.setSerie(entry.serie());
                series.setDefault(true);
                seriesProvider.persist(series);
            }
            auditor.record(scope, "company.created", "company", company.getId(), Map.of("ruc", company.getRuc()));
            return modelToRepresentation.toRepresentation(company);
        }, view -> view);
    }

    @Operation(operationId = "listCompanies")
    @GET
    @Transactional
    public PageRepresentation<CompanyRepresentation> list(
            @PathParam("domain") String domainName, @QueryParam("ruc") String ruc, @QueryParam("ruc__contains") String rucContains,
            @QueryParam("razon_social__icontains") String razonSocialIcontains, @QueryParam("sunat_env") String sunatEnv,
            @QueryParam("active") String active, @QueryParam("xh_id__in") String ids, @QueryParam("prn__in") String prns,
            @QueryParam("xh_href__in") String hrefs,
            @QueryParam("q") String q, @QueryParam("ordering") String ordering,
            @QueryParam("limit") Integer limit, @QueryParam("offset") Integer offset) {
        UUID domainId = access.idOf(domainName);
        access.enter(domainId);
        int size = PageRepresentation.limit(limit);
        int from = PageRepresentation.offset(offset);
        java.util.Map<String, String> filters = new java.util.LinkedHashMap<>();
        filters.put("ruc", ruc);
        filters.put("ruc__contains", rucContains);
        filters.put("razon_social__icontains", razonSocialIcontains);
        filters.put("sunat_env", sunatEnv);
        filters.put("active", active);
        filters.put("xh_id__in", ids);
        filters.put("prn__in", prns);
        filters.put("xh_href__in", hrefs);
        filters.put("q", q);
        io.github.projectopenubl.xhandler.models.jpa.filters.ListQuery query = new io.github.projectopenubl.xhandler.models.jpa.filters.ListQuery(
                filters, ordering);
        // pulp's queryset scoping: every company with view_company on the model or the domain, else
        // those with it on the object
        Rbac.Scope visible = rbac.scope(Permission.VIEW_COMPANY, domainId);
        java.util.Set<UUID> only = visible.all() ? null : visible.ids();
        return PageRepresentation.of(companyProvider.searchCompanies(query, only, from, size).stream().map(modelToRepresentation::toRepresentation)
                .toList(), companyProvider.countCompanies(query, only), size, from);
    }

    @Operation(operationId = "getCompany")
    @GET
    @Path("/{companyId}")
    @Transactional
    public CompanyRepresentation get(@PathParam("domain") String domainName, @PathParam("companyId") UUID companyId) {
        UUID domainId = access.idOf(domainName);
        access.enter(domainId);
        return modelToRepresentation.toRepresentation(companyManager.getCompany(companyId));
    }

    /**
     * Deletes the company for good with its data, as pulpcore deletes a repository (DESIGN.md §6):
     * its documents, receptions, reports, drafts, series, credentials, keys and files go in a job.
     * Refused while it is busy (a document waiting for SUNAT or a job about it). The row lock waits
     * for running emits (they share-lock the company); once this commits the company is gone for
     * every endpoint ({@code deleted_at}) and its RUC claim is released ({@code active} false).
     */
    @APIResponse(responseCode = "202", description = "La empresa se está eliminando; la borra una tarea.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = io.github.projectopenubl.xhandler.representations.idm.AsyncOperationResponse.class)))
    @APIResponse(responseCode = "409", description = "La empresa tiene comprobantes esperando a SUNAT o tareas en curso.",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "deleteCompany")
    @DELETE
    @Path("/{companyId}")
    @Transactional
    public Response delete(@PathParam("domain") String domainName, @PathParam("companyId") UUID companyId) {
        UUID domainId = access.idOf(domainName);
        DomainScope scope = access.enter(domainId);
        CompanyModel company = companyManager.getCompanyForUpdate(companyId);
        if (companyProvider.isBusy(companyId)) {
            throw ApiException.conflict("company_busy",
                    "La empresa tiene comprobantes esperando la respuesta de SUNAT o tareas en curso. Elimínela cuando terminen.");
        }
        company.setActive(false);
        company.setDeletedAt(Instant.now());
        JobModel job = jobs.enqueue(scope, CompanyDeletionJob.NAME, 3, Map.of("company_id", companyId.toString()),
                List.of(io.github.projectopenubl.xhandler.utils.Prn.company(companyId)), null);
        auditor.record(scope, "company.deleted", "company", companyId, Map.of("ruc", company.getRuc()));
        return TaskResource.accepted(domainName, job);
    }

    /** Stops the company from issuing documents (its documents stay readable and keep going to SUNAT). */
    @Operation(operationId = "deactivateCompany")
    @POST
    @Path("/{companyId}/deactivate")
    @Transactional
    public CompanyRepresentation deactivate(@PathParam("domain") String domainName, @PathParam("companyId") UUID companyId) {
        UUID domainId = access.idOf(domainName);
        DomainScope scope = access.enter(domainId);
        CompanyModel company = companyManager.getCompanyForUpdate(companyId);
        if (company.isActive()) {
            company.setActive(false);
            auditor.record(scope, "company.deactivated", "company", companyId, Map.of());
        }
        return modelToRepresentation.toRepresentation(company);
    }

    /** Lets a deactivated company issue again; refused if another company verified its RUC meanwhile. */
    @APIResponse(responseCode = "200", description = "La empresa reactivada.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = CompanyRepresentation.class)))
    @APIResponse(responseCode = "409", description = "Otra empresa verificó el mismo RUC.",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "activateCompany")
    @POST
    @Path("/{companyId}/activate")
    @Transactional
    public CompanyRepresentation activate(@PathParam("domain") String domainName, @PathParam("companyId") UUID companyId) {
        UUID domainId = access.idOf(domainName);
        DomainScope scope = access.enter(domainId);
        CompanyModel company = companyManager.getCompanyForUpdate(companyId);
        if (!company.isActive()) {
            company.setActive(true);
            try {
                companyProvider.flush();
            } catch (PersistenceException e) {
                if (Constraints.violated(e).filter("company_ruc_env_verified"::equals).isPresent()) {
                    throw ApiException.conflict("ruc_claimed",
                            "Otra empresa ya verificó este RUC en la plataforma: no se puede reactivar.");
                }
                throw e;
            }
            auditor.record(scope, "company.activated", "company", companyId, Map.of());
        }
        return modelToRepresentation.toRepresentation(company);
    }

    @Operation(operationId = "listSeries")
    @GET
    @Path("/{companyId}/series")
    @Transactional
    public List<SeriesRepresentation> series(@PathParam("domain") String domainName, @PathParam("companyId") UUID companyId) {
        UUID domainId = access.idOf(domainName);
        access.enter(domainId);
        CompanyModel company = companyManager.getCompany(companyId);
        List<SeriesModel> series = seriesProvider.getSeries(company.getId(), company.getSunatEnv());
        return series.stream().map(modelToRepresentation::toRepresentation).toList();
    }

    @APIResponse(responseCode = "201", description = "Serie creada (también la respuesta repetida de una Idempotency-Key ya usada).",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = SeriesRepresentation.class)))
    @APIResponse(responseCode = "409", description = "La serie ya existe, o Idempotency-Key en proceso.",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "createSeries")
    @POST
    @Path("/{companyId}/series")
    public Response createSeries(@PathParam("domain") String domainName, @PathParam("companyId") UUID companyId,
            @HeaderParam("Idempotency-Key") String idempotencyKey, @Valid CreateSeriesRepresentation request) {
        UUID domainId = access.idOf(domainName);
        return idempotency.create(domainId, idempotencyKey, idempotency.hash("series", companyId, request), () -> {
            DomainScope scope = access.enter(domainId);
            CompanyModel company = companyManager.getCompany(companyId);
            SeriesModel series = seriesProvider.newSeries(Ids.newId());
            series.setDomainId(domainId);
            series.setCompanyId(company.getId());
            series.setSunatEnv(company.getSunatEnv());
            // Onboarding from another provider: continue its numbering (DESIGN.md §9.2.1, 1033)
            representationToModel.updateSeries(request, series);
            try {
                seriesProvider.persist(series);
                seriesProvider.flush();
            } catch (PersistenceException e) {
                if (Constraints.violated(e).isPresent()) {
                    throw ApiException.conflict("series_exists", "La serie ya existe.");
                }
                throw e;
            }
            auditor.record(scope, "series.created", "series", series.getId(),
                    Map.of("tipo_comprobante", series.getTipoComprobante(), "serie", series.getSerie(), "next_number", series.getNextNumber()));
            return modelToRepresentation.toRepresentation(series);
        }, view -> view);
    }

    /**
     * Moves a series' next number forward or (de)activates it (DESIGN.md §8, §10.8). Each change is
     * a compare-and-set on the series row, which an emit holds locked until it commits: a number is
     * never handed out twice, and once deactivation commits no emit can take the series.
     */
    @APIResponse(responseCode = "200", description = "La serie actualizada.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = SeriesRepresentation.class)))
    @APIResponse(responseCode = "409", description = "El siguiente número retrocedería por debajo de los ya usados.",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "updateSeries", summary = "Cambia el siguiente número de una serie, o la activa o desactiva")
    @PUT
    @Path("/{companyId}/series/{seriesId}")
    @Transactional
    public SeriesRepresentation updateSeries(@PathParam("domain") String domainName, @PathParam("companyId") UUID companyId,
            @PathParam("seriesId") UUID seriesId, @Valid UpdateSeriesRepresentation request) {
        UUID domainId = access.idOf(domainName);
        DomainScope scope = access.enter(domainId);
        companyManager.getCompany(companyId);
        if (!seriesProvider.seriesExists(companyId, seriesId)) {
            throw ApiException.notFound();
        }
        Map<String, Object> changes = new java.util.LinkedHashMap<>();
        if (request.nextNumber() != null) {
            // Forward only, against the counter as it is when the row lock is ours
            int moved = seriesProvider.moveNextNumber(seriesId, request.nextNumber());
            if (moved == 0) {
                throw ApiException.conflict("series_number_used",
                        "La serie ya usó números hasta " + (current(seriesId).getNextNumber() - 1) + "; el siguiente número no puede retroceder.");
            }
            changes.put("next_number", request.nextNumber());
        }
        if (request.active() != null) {
            seriesProvider.setActive(seriesId, request.active());
            changes.put("active", request.active());
        }
        if (!changes.isEmpty()) {
            auditor.record(scope, request.active() != null && !request.active() ? "series.deactivated" : "series.updated", "series", seriesId,
                    changes);
        }
        return modelToRepresentation.toRepresentation(current(seriesId));
    }

    /** The series row as committed so far in this transaction (the native updates bypass the session). */
    private SeriesModel current(UUID seriesId) {
        SeriesModel series = seriesProvider.getSeries(seriesId).orElse(null);
        seriesProvider.refresh(series);
        return series;
    }



}
