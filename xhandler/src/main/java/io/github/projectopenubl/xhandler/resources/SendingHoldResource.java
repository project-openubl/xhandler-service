package io.github.projectopenubl.xhandler.resources;

import io.github.projectopenubl.xhandler.managers.AuditManager;
import io.github.projectopenubl.xhandler.models.CompanyProvider;
import io.github.projectopenubl.xhandler.models.JobQueueProvider;
import io.github.projectopenubl.xhandler.models.SendingHoldProvider;
import io.github.projectopenubl.xhandler.models.jpa.filters.Filters;
import io.github.projectopenubl.xhandler.representations.idm.PageRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.SendingHoldRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.SendingHoldRequestRepresentation;
import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import io.github.projectopenubl.xhandler.security.DomainAccess;
import io.github.projectopenubl.xhandler.security.DomainScope;
import io.github.projectopenubl.xhandler.security.Permission.Model;
import io.github.projectopenubl.xhandler.security.policy.CreationHooks;
import io.github.projectopenubl.xhandler.utils.Ids;
import io.github.projectopenubl.xhandler.utils.Prn;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Response;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;

/**
 * Pauses of the sending to SUNAT (DESIGN.md §24.1), a resource of the domain rather than a field of
 * it (pulpcore's Domain carries only its own fields): a hold on the whole domain or on one company.
 * While a hold exists the reconciler sends none of the documents it covers.
 */
@Path("/{domain}/api/v1/sending-holds")
public class SendingHoldResource {

    private final DomainAccess access;
    private final SendingHoldProvider holds;
    private final CompanyProvider companyProvider;
    private final JobQueueProvider jobQueueProvider;
    private final AuditManager auditor;
    private final CreationHooks creationHooks;

    public SendingHoldResource(DomainAccess access, SendingHoldProvider holds, CompanyProvider companyProvider, JobQueueProvider jobQueueProvider,
            AuditManager auditor, CreationHooks creationHooks) {
        this.creationHooks = creationHooks;
        this.access = access;
        this.holds = holds;
        this.companyProvider = companyProvider;
        this.jobQueueProvider = jobQueueProvider;
        this.auditor = auditor;
    }

    @Operation(operationId = "listSendingHolds", summary = "Pausas del envío a SUNAT del dominio y de sus empresas")
    @GET
    @Transactional
    public PageRepresentation<SendingHoldRepresentation> list(@PathParam("domain") String domain, @QueryParam("company") String company,
            @QueryParam("company__isnull") String companyIsNull, @QueryParam("xh_id__in") String ids, @QueryParam("prn__in") String prns,
            @QueryParam("xh_href__in") String hrefs, @QueryParam("q") String q, @QueryParam("ordering") String ordering,
            @QueryParam("limit") Integer limit, @QueryParam("offset") Integer offset) {
        access.enter(access.idOf(domain));
        Map<String, String> filters = new LinkedHashMap<>();
        filters.put("company", company);
        filters.put("company__isnull", companyIsNull);
        filters.put("xh_id__in", ids);
        filters.put("prn__in", prns);
        filters.put("xh_href__in", hrefs);
        filters.put("q", q);
        int size = PageRepresentation.limit(limit);
        int from = PageRepresentation.offset(offset);
        List<SendingHoldRepresentation> items = holds.list(filters, ordering, size, from).stream().map(h -> view(domain, h)).toList();
        return PageRepresentation.of(items, holds.count(filters), size, from);
    }

    @Operation(operationId = "getSendingHold")
    @GET
    @Path("/{holdId}")
    @Transactional
    public SendingHoldRepresentation get(@PathParam("domain") String domain, @PathParam("holdId") UUID holdId) {
        access.enter(access.idOf(domain));
        return view(domain, holds.get(holdId).orElseThrow(ApiException::notFound));
    }

    @APIResponse(responseCode = "201", description = "Envío pausado.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = SendingHoldRepresentation.class)))
    @APIResponse(responseCode = "400", description = "Ya está en pausa, o la empresa no existe.",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "createSendingHold", summary = "Pausa el envío a SUNAT del dominio o de una empresa")
    @POST
    @Transactional
    public Response create(@PathParam("domain") String domain, SendingHoldRequestRepresentation request) {
        UUID domainId = access.idOf(domain);
        DomainScope scope = access.enter(domainId);
        UUID companyId = null;
        if (request != null && request.company() != null && !request.company().isBlank()) {
            List<UUID> ids = Filters.hrefs(request.company(), "xhandler.company", "company");
            companyId = ids.size() == 1 ? ids.get(0) : null;
            UUID id = companyId;
            if (id == null || companyProvider.getCompany(id).filter(c -> c.getDeletedAt() == null).isEmpty()) {
                throw ApiException.field("company", "La empresa no existe.");
            }
        }
        UUID holdId = Ids.newId();
        if (!holds.add(holdId, domainId, companyId, scope.actor().auditName())) {
            throw ApiException.field(companyId == null ? "non_field_errors" : "company",
                    companyId == null ? "El envío del dominio ya está en pausa." : "El envío de la empresa ya está en pausa.");
        }
        auditor.record(scope, companyId == null ? "domain.sending_held" : "company.sending_held", companyId == null ? "domain" : "company",
                companyId == null ? domainId : companyId);
        creationHooks.afterCreate("sending-holds", Model.SENDING_HOLD, holdId);
        jobQueueProvider.notifyReconcile();
        return Response.status(201).entity(view(domain, holds.get(holdId).orElseThrow())).build();
    }

    @APIResponse(responseCode = "204", description = "Envío reanudado.")
    @Operation(operationId = "deleteSendingHold", summary = "Reanuda el envío a SUNAT (quita la pausa)")
    @DELETE
    @Path("/{holdId}")
    @Transactional
    public Response delete(@PathParam("domain") String domain, @PathParam("holdId") UUID holdId) {
        UUID domainId = access.idOf(domain);
        DomainScope scope = access.enter(domainId);
        SendingHoldProvider.Hold hold = holds.get(holdId).orElseThrow(ApiException::notFound);
        holds.delete(holdId);
        auditor.record(scope, hold.companyId() == null ? "domain.sending_released" : "company.sending_released",
                hold.companyId() == null ? "domain" : "company", hold.companyId() == null ? domainId : hold.companyId());
        jobQueueProvider.notifyReconcile();
        return Response.noContent().build();
    }

    private static SendingHoldRepresentation view(String domain, SendingHoldProvider.Hold h) {
        return new SendingHoldRepresentation(ApiPaths.domainApi(domain) + "sending-holds/" + h.id() + "/", Prn.of("sendinghold", h.id()),
                h.createdAt(), h.updatedAt(), h.companyId() == null ? null : ApiPaths.domainApi(domain) + "companies/" + h.companyId() + "/",
                h.createdBy());
    }
}
