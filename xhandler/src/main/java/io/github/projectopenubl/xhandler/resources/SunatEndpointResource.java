package io.github.projectopenubl.xhandler.resources;

import io.github.projectopenubl.xhandler.models.JobQueueProvider;
import io.github.projectopenubl.xhandler.models.PlatformProvider;
import io.github.projectopenubl.xhandler.representations.idm.EndpointRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.EndpointUpdateRepresentation;
import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import io.github.projectopenubl.xhandler.security.PlatformAdmin;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import java.util.List;
import org.eclipse.microprofile.openapi.annotations.Operation;

/**
 * SUNAT's services as the platform sends to them (DESIGN.md §24.1): breaker state, concurrency cap
 * and pause. Platform-wide (call it under the default domain) and superuser-only: the resource
 * declares no access policy, so pulpcore's fallback (admin only) applies.
 */
@Path("/{domain}/api/v1/sunat-endpoints")
public class SunatEndpointResource {

    private final PlatformProvider platform;
    private final JobQueueProvider jobQueueProvider;
    private final PlatformAdmin admin;

    public SunatEndpointResource(PlatformProvider platform, JobQueueProvider jobQueueProvider, PlatformAdmin admin) {
        this.platform = platform;
        this.jobQueueProvider = jobQueueProvider;
        this.admin = admin;
    }

    @Operation(operationId = "listSunatEndpoints", summary = "Servicios de SUNAT: breaker, límite y pausa")
    @GET
    @Transactional
    public List<EndpointRepresentation> list() {
        admin.require();
        return platform.getEndpoints().stream().map(SunatEndpointResource::view).toList();
    }

    @Operation(operationId = "getSunatEndpoint")
    @GET
    @Path("/{id}")
    @Transactional
    public EndpointRepresentation get(@PathParam("id") String id) {
        admin.require();
        PlatformProvider.EndpointRow row = platform.getEndpoint(id);
        if (row == null) {
            throw ApiException.notFound();
        }
        return view(row);
    }

    @Operation(operationId = "partialUpdateSunatEndpoint", summary = "Cambia el límite de envíos simultáneos de un servicio de SUNAT")
    @PATCH
    @Path("/{id}")
    @Transactional
    public EndpointRepresentation update(@PathParam("id") String id, EndpointUpdateRepresentation update) {
        if (update == null || update.concurrencyCap() == null || update.concurrencyCap() < 1) {
            throw ApiException.field("concurrency_cap", "Debe ser al menos 1.");
        }
        admin.require();
        return updated(id, platform.setEndpointConcurrencyCap(id, update.concurrencyCap()));
    }

    @Operation(operationId = "holdSunatEndpoint", summary = "Pausa un servicio de SUNAT")
    @POST
    @Path("/{id}/hold")
    @Transactional
    public EndpointRepresentation hold(@PathParam("id") String id) {
        admin.require();
        return updated(id, platform.setEndpointPaused(id, true));
    }

    @Operation(operationId = "releaseSunatEndpoint", summary = "Reanuda un servicio de SUNAT")
    @POST
    @Path("/{id}/release")
    @Transactional
    public EndpointRepresentation release(@PathParam("id") String id) {
        admin.require();
        return updated(id, platform.setEndpointPaused(id, false));
    }

    private EndpointRepresentation updated(String id, int updated) {
        if (updated == 0) {
            throw ApiException.notFound();
        }
        jobQueueProvider.notifyReconcile();
        return view(platform.getEndpoint(id));
    }

    private static EndpointRepresentation view(PlatformProvider.EndpointRow r) {
        return new EndpointRepresentation(r.id(), r.breakerState(), r.breakerUntil(), r.concurrencyCap(), r.paused());
    }
}
