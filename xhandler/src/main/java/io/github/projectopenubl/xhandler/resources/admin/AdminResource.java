package io.github.projectopenubl.xhandler.resources.admin;

import io.github.projectopenubl.xhandler.jobs.JobStore;
import io.github.projectopenubl.xhandler.managers.AuditManager;
import io.github.projectopenubl.xhandler.managers.DocumentControlManager;
import io.github.projectopenubl.xhandler.managers.KeyRotationManager;
import io.github.projectopenubl.xhandler.models.CompanyModel;
import io.github.projectopenubl.xhandler.models.CompanyProvider;
import io.github.projectopenubl.xhandler.models.EmailProvider;
import io.github.projectopenubl.xhandler.models.JobQueueProvider;
import io.github.projectopenubl.xhandler.models.MaintenanceProvider;
import io.github.projectopenubl.xhandler.models.PlatformProvider;
import io.github.projectopenubl.xhandler.models.DocumentModel;
import io.github.projectopenubl.xhandler.models.DomainModel;
import io.github.projectopenubl.xhandler.models.DomainProvider;
import io.github.projectopenubl.xhandler.models.utils.ModelToRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.BulkRetryRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.CountRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.DocumentStateRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.EndpointRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.EndpointUpdateRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.JobStateRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.MigrationRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.PageRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.admin.AdminCompanyRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.admin.AdminDomainRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.admin.CompanySendingRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.admin.EmailSuppressionRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.admin.JobSummaryRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.admin.KeyRotationRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.admin.PartitionsRepairedRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.admin.DomainSendingRepresentation;
import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import io.github.projectopenubl.xhandler.security.Actor;
import io.github.projectopenubl.xhandler.security.PlatformAdmin;
import io.github.projectopenubl.xhandler.security.Role;
import io.github.projectopenubl.xhandler.security.DomainAccess;
import io.github.projectopenubl.xhandler.security.DomainScope;
import io.github.projectopenubl.xhandler.utils.Deadlines;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.QueryParam;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.extensions.Extension;

/**
 * Platform administration for operators (DESIGN.md §15, §24.1; docs/runbooks). Every call needs the
 * {@code platform-admin} role; actions on domain data are written to that domain's audit log.
 * Documented in the admin OpenAPI document only ({@link AdminOpenApi#PROFILE}).
 */
@Extension(name = AdminOpenApi.PROFILE_EXTENSION, value = "")
@Path("/api/admin/v1")
public class AdminResource {

    private final ModelToRepresentation modelToRepresentation;
    private final MaintenanceProvider maintenanceProvider;
    private final JobQueueProvider jobQueueProvider;
    private final EmailProvider emailProvider;
    private final DomainProvider domainProvider;
    private final CompanyProvider companyProvider;
    private final PlatformAdmin admin;
    private final DomainAccess access;
    private final DocumentControlManager control;
    private final JobStore jobs;
    private final KeyRotationManager rotation;
    private final AuditManager auditor;
    private final PlatformProvider platform;

    public AdminResource(PlatformAdmin admin, DomainAccess access, DocumentControlManager control, JobStore jobs, KeyRotationManager rotation,
            AuditManager auditor, PlatformProvider platform, CompanyProvider companyProvider,
            DomainProvider domainProvider, EmailProvider emailProvider, JobQueueProvider jobQueueProvider, MaintenanceProvider maintenanceProvider,
            ModelToRepresentation modelToRepresentation) {
        this.modelToRepresentation = modelToRepresentation;
        this.maintenanceProvider = maintenanceProvider;
        this.jobQueueProvider = jobQueueProvider;
        this.emailProvider = emailProvider;
        this.domainProvider = domainProvider;
        this.companyProvider = companyProvider;
        this.admin = admin;
        this.access = access;
        this.control = control;
        this.jobs = jobs;
        this.rotation = rotation;
        this.auditor = auditor;
        this.platform = platform;
    }

    // --- documents (requeue-document, retry, hold, release) ---------------------

    @Operation(operationId = "adminRetryDocument", summary = "Reintenta un documento de cualquier dominio")
    @POST
    @Path("/documents/{id}/retry")
    @Transactional
    public DocumentStateRepresentation retry(@PathParam("id") UUID id) {
        return state(control.retry(openDocumentDomain(id), id));
    }

    @Operation(operationId = "adminHoldDocument", summary = "Retiene un documento de cualquier dominio")
    @POST
    @Path("/documents/{id}/hold")
    @Transactional
    public DocumentStateRepresentation hold(@PathParam("id") UUID id) {
        return state(control.hold(openDocumentDomain(id), id));
    }

    @Operation(operationId = "adminReleaseDocument", summary = "Libera un documento retenido")
    @POST
    @Path("/documents/{id}/release")
    @Transactional
    public DocumentStateRepresentation release(@PathParam("id") UUID id) {
        return state(control.release(openDocumentDomain(id), id));
    }

    @Operation(operationId = "adminRetryDomainDocuments", summary = "Reintenta en bloque los documentos de un dominio que cumplan el filtro")
    @POST
    @Path("/domains/{domain}/retry")
    @Transactional
    public CountRepresentation bulkRetry(@PathParam("domain") String domainName, BulkRetryRepresentation filter) {
        UUID domainId = domainIdOf(domainName);
        DomainScope scope = openDomain(domainId);
        BulkRetryRepresentation f = filter == null ? new BulkRetryRepresentation(null, null, null, null) : filter;
        return new CountRepresentation(control.retryWhere(scope, f.companyId(), f.status(), f.from(), f.to()));
    }

    // --- domains of the platform (§1.2): account metadata, never documents ----------

    @Operation(operationId = "adminListDomains", summary = "Dominios de la plataforma, los más nuevos primero (filtro por nombre, descripción o id)")
    @GET
    @Path("/domains")
    @Transactional
    public PageRepresentation<AdminDomainRepresentation> domains(@QueryParam("q") String q, @QueryParam("limit") Integer limit,
            @QueryParam("offset") Integer offset) {
        admin.require();
        int size = PageRepresentation.limit(limit);
        int from = PageRepresentation.offset(offset);
        String query = q == null ? null : q.strip();
        return new PageRepresentation<>(platform.getDomains(query, size, from).stream().map(AdminResource::domain).toList(), size, from);
    }

    @Operation(operationId = "adminGetDomain", summary = "Un dominio de la plataforma")
    @GET
    @Path("/domains/{domain}")
    @Transactional
    public AdminDomainRepresentation domain(@PathParam("domain") String domainName) {
        UUID domainId = domainIdOf(domainName);
        admin.require();
        return domain(platform.getDomain(domainId).orElseThrow(ApiException::notFound));
    }

    /** The companies of a domain, to hold them; the read is in the domain's audit log. */
    @Operation(operationId = "adminListDomainCompanies", summary = "Empresas de un dominio (queda auditado)")
    @GET
    @Path("/domains/{domain}/companies")
    @Transactional
    public List<AdminCompanyRepresentation> domainCompanies(@PathParam("domain") String domainName) {
        UUID domainId = domainIdOf(domainName);
        DomainScope scope = openDomain(domainId);
        List<AdminCompanyRepresentation> companies = companyProvider.getCompanies(0, 1000).stream()
                .map(c -> new AdminCompanyRepresentation(c.getId(), c.getRuc(), c.getRazonSocial(), c.getSunatEnv(), c.getEmissionMode(),
                        c.getRucVerifiedAt(), c.isSendingPaused()))
                .toList();
        auditor.record(scope, "domain.companies_listed", "domain", domainId);
        return companies;
    }

    // --- holds per domain and company ---------------------------------------------

    @Operation(operationId = "adminHoldDomainSending", summary = "Pausa los envíos a SUNAT de un dominio")
    @POST
    @Path("/domains/{domain}/hold")
    @Transactional
    public DomainSendingRepresentation holdDomain(@PathParam("domain") String domainName) {
        UUID domainId = domainIdOf(domainName);
        return pauseDomain(domainId, true);
    }

    @Operation(operationId = "adminReleaseDomainSending", summary = "Reanuda los envíos a SUNAT de un dominio")
    @POST
    @Path("/domains/{domain}/release")
    @Transactional
    public DomainSendingRepresentation releaseDomain(@PathParam("domain") String domainName) {
        UUID domainId = domainIdOf(domainName);
        return pauseDomain(domainId, false);
    }

    @Operation(operationId = "adminHoldCompanySending", summary = "Pausa los envíos a SUNAT de una empresa")
    @POST
    @Path("/domains/{domain}/companies/{companyId}/hold")
    @Transactional
    public CompanySendingRepresentation holdCompany(@PathParam("domain") String domainName, @PathParam("companyId") UUID companyId) {
        UUID domainId = domainIdOf(domainName);
        return pauseCompany(domainId, companyId, true);
    }

    @Operation(operationId = "adminReleaseCompanySending", summary = "Reanuda los envíos a SUNAT de una empresa")
    @POST
    @Path("/domains/{domain}/companies/{companyId}/release")
    @Transactional
    public CompanySendingRepresentation releaseCompany(@PathParam("domain") String domainName, @PathParam("companyId") UUID companyId) {
        UUID domainId = domainIdOf(domainName);
        return pauseCompany(domainId, companyId, false);
    }

    /** Bounce processing (§26.5): the platform's email provider reports hard bounces and complaints. */
    @Operation(operationId = "adminSuppressEmail", summary = "Suprime un correo de un dominio (rebote o queja)")
    @POST
    @Path("/domains/{domain}/email-suppressions")
    @Transactional
    public EmailSuppressionRepresentation suppressEmail(@PathParam("domain") String domainName, EmailSuppressionRepresentation body) {
        UUID domainId = domainIdOf(domainName);
        DomainScope scope = openDomain(domainId);
        String address = body == null ? null : body.address();
        if (address == null || !address.contains("@")) {
            throw ApiException.invalid("invalid_request", "Indique el correo.", null);
        }
        String reason = body.reason() == null ? "hard_bounce" : body.reason();
        emailProvider.suppressEmail(domainId, address, reason);
        auditor.record(scope, "email.suppressed", "email", null, Map.of("address", address, "reason", reason));
        return new EmailSuppressionRepresentation(address, reason);
    }

    // --- endpoints (endpoint-status, hold/release per endpoint) ---------------------

    @Operation(operationId = "adminListEndpoints", summary = "Servicios de SUNAT: breaker, límite y pausa")
    @GET
    @Path("/endpoints")
    @Transactional
    public List<EndpointRepresentation> endpoints() {
        admin.require();
        return platform.getEndpoints().stream().map(AdminResource::endpoint).toList();
    }

    @Operation(operationId = "adminHoldEndpoint", summary = "Pausa un servicio de SUNAT")
    @POST
    @Path("/endpoints/{id}/hold")
    @Transactional
    public EndpointRepresentation holdEndpoint(@PathParam("id") String id) {
        admin.require();
        return endpointUpdated(id, platform.setEndpointPaused(id, true));
    }

    @Operation(operationId = "adminReleaseEndpoint", summary = "Reanuda un servicio de SUNAT")
    @POST
    @Path("/endpoints/{id}/release")
    @Transactional
    public EndpointRepresentation releaseEndpoint(@PathParam("id") String id) {
        admin.require();
        return endpointUpdated(id, platform.setEndpointPaused(id, false));
    }

    @Operation(operationId = "adminUpdateEndpoint", summary = "Cambia el límite de envíos simultáneos de un servicio de SUNAT")
    @PUT
    @Path("/endpoints/{id}")
    @Transactional
    public EndpointRepresentation setEndpoint(@PathParam("id") String id, EndpointUpdateRepresentation update) {
        if (update == null || update.concurrencyCap() == null || update.concurrencyCap() < 1) {
            throw ApiException.invalid("invalid_request", "concurrency_cap debe ser al menos 1.", null);
        }
        admin.require();
        return endpointUpdated(id, platform.setEndpointConcurrencyCap(id, update.concurrencyCap()));
    }

    // --- jobs (cancel-job, purge-jobs) ------------------------------------------------

    @Operation(operationId = "adminGetJob", summary = "Un trabajo de cualquier dominio")
    @GET
    @Path("/jobs/{id}")
    @Transactional
    public JobSummaryRepresentation job(@PathParam("id") UUID id) {
        admin.require();
        PlatformProvider.JobSummary r = platform.getJobSummary(id).orElseThrow(ApiException::notFound);
        return new JobSummaryRepresentation(id, r.name(), r.state(), r.worker(), r.error());
    }

    @Operation(operationId = "adminCancelJob", summary = "Cancela un trabajo de cualquier dominio")
    @POST
    @Path("/jobs/{id}/cancel")
    @Transactional
    public JobStateRepresentation cancelJob(@PathParam("id") UUID id) {
        admin.require();
        String state = platform.cancelJob(id)
                .orElseThrow(() -> ApiException.conflict("job_not_cancelable", "El trabajo no existe o ya terminó."));
        return new JobStateRepresentation(id, state);
    }

    @Operation(operationId = "adminPurgeJobs", summary = "Borra los trabajos terminados más antiguos que older_than_hours (7 días por defecto)")
    @POST
    @Path("/jobs/purge")
    @Transactional
    public CountRepresentation purgeJobs(@QueryParam("older_than_hours") Integer hours) {
        admin.require();
        return new CountRepresentation(jobs.purge(Duration.ofHours(hours == null ? 24 * 7 : Math.max(1, hours))));
    }

    // --- keys and migrations (rotate-keys, migration-status) --------------------------

    @Operation(operationId = "adminRotateKeys", summary = "Re-cifra todos los secretos y llaves con la llave maestra actual")
    @POST
    @Path("/keys/rotate")
    public KeyRotationRepresentation rotateKeys() {
        admin.require();
        KeyRotationManager.Result result = rotation.rewrapAll();
        return new KeyRotationRepresentation(result.domains(), result.credentials(), result.signingKeys());
    }

    @Operation(operationId = "adminListMigrations", summary = "Migraciones de la base de datos aplicadas")
    @GET
    @Path("/migrations")
    @Transactional
    public List<MigrationRepresentation> migrations() {
        admin.require();
        return platform.getMigrations().stream()
                .map(m -> new MigrationRepresentation(m.version(), m.description(), m.success() ? "Success" : "Failed", m.installedOn())).toList();
    }

    // --- data repair -------------------------------------------------------------------

    /** Creates missing partitions now (normally a daily schedule). */
    @Operation(operationId = "adminRepairPartitions", summary = "Crea ahora las particiones que falten")
    @POST
    @Path("/repair/partitions")
    @Transactional
    public PartitionsRepairedRepresentation repairPartitions() {
        admin.require();
        LocalDate today = Deadlines.todayInLima();
        maintenanceProvider.ensurePartitions(today);
        return new PartitionsRepairedRepresentation(today.toString());
    }

    /** Makes due again any non-definitive document no automatic attempt would pick up. */
    @Operation(operationId = "adminRequeueStuckDocuments", summary = "Vuelve a programar los documentos atascados")
    @POST
    @Path("/repair/requeue-stuck")
    @Transactional
    public CountRepresentation requeueStuck() {
        admin.require();
        int n = platform.requeueStuckDocuments();
        notifyReconcile();
        return new CountRepresentation(n);
    }

    // ---------------------------------------------------------------------------------

    private DomainScope openDocumentDomain(UUID documentId) {
        String name = admin.require();
        UUID domain = platform.getDocumentDomain(documentId).orElseThrow(ApiException::notFound);
        return scope(domain, name);
    }

    /** The document's state, with its domain's name for links (the domain is open). */
    private DocumentStateRepresentation state(DocumentModel document) {
        String domainName = domainProvider.getDomain(document.getDomainId()).map(DomainModel::getName).orElse(null);
        return modelToRepresentation.toStateRepresentation(document, domainName);
    }

    private DomainScope openDomain(UUID domainId) {
        return scope(domainId, admin.require());
    }

    private DomainScope scope(UUID domainId, String adminName) {
        access.enterAsPlatform(domainId);
        if (domainProvider.getDomain(domainId).orElse(null) == null) {
            throw ApiException.notFound();
        }
        return new DomainScope(domainId, new Actor("admin", adminName.substring("admin:".length()), false), Role.PLATFORM);
    }

    private DomainSendingRepresentation pauseDomain(UUID domainId, boolean paused) {
        DomainScope scope = openDomain(domainId);
        DomainModel domain = domainProvider.getDomainForUpdate(domainId).orElseThrow(ApiException::notFound);
        domain.setSendingPaused(paused);
        auditor.record(scope, paused ? "domain.sending_held" : "domain.sending_released", "domain", domainId);
        notifyReconcile();
        return new DomainSendingRepresentation(domainId, paused);
    }

    private CompanySendingRepresentation pauseCompany(UUID domainId, UUID companyId, boolean paused) {
        DomainScope scope = openDomain(domainId);
        CompanyModel company = companyProvider.getCompanyForUpdate(companyId).orElse(null);
        if (company == null) {
            throw ApiException.notFound();
        }
        company.setSendingPaused(paused);
        auditor.record(scope, paused ? "company.sending_held" : "company.sending_released", "company", companyId);
        notifyReconcile();
        return new CompanySendingRepresentation(companyId, paused);
    }

    /** After an endpoint update ({@code admin.require()} already called): 404 when unknown, else wakes the reconciler. */
    private EndpointRepresentation endpointUpdated(String id, int updated) {
        if (updated == 0) {
            throw ApiException.notFound();
        }
        notifyReconcile();
        return endpoint(platform.getEndpoint(id));
    }

    private void notifyReconcile() {
        jobQueueProvider.notifyReconcile();
    }

    private static EndpointRepresentation endpoint(PlatformProvider.EndpointRow r) {
        return new EndpointRepresentation(r.id(), r.breakerState(), r.breakerUntil(), r.concurrencyCap(), r.paused());
    }

    private static AdminDomainRepresentation domain(PlatformProvider.DomainRow t) {
        return new AdminDomainRepresentation(t.id(), t.name(), t.description(), t.status(), t.createdBy(),
                t.createdAt(), t.sendingPaused(), t.auditHold(), t.archivePlan(), t.deleteAfter(), t.companies());
    }

    /** The id of the named domain, after the platform check, so names don't leak to non-admins. */
    private UUID domainIdOf(String name) {
        admin.require();
        return access.idOf(name);
    }
}
