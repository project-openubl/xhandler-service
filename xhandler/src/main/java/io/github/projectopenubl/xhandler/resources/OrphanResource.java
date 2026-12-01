package io.github.projectopenubl.xhandler.resources;

import io.github.projectopenubl.xhandler.jobs.Jobs;
import io.github.projectopenubl.xhandler.jobs.handlers.OrphanCleanupJob;
import io.github.projectopenubl.xhandler.models.JobModel;
import io.github.projectopenubl.xhandler.representations.idm.AsyncOperationResponse;
import io.github.projectopenubl.xhandler.representations.idm.OrphansCleanupRepresentation;
import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import io.github.projectopenubl.xhandler.security.DomainAccess;
import io.github.projectopenubl.xhandler.security.DomainScope;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.core.Response;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;

/**
 * pulpcore's {@code orphans/cleanup/} (viewsets/orphans.py): a task deletes the domain's files no row
 * references any more (left by deleted exports, exporters, companies…), older than the protection
 * time. Superuser-only, as pulp's (no access policy).
 */
@Path("/{domain}/api/v1/orphans/cleanup")
public class OrphanResource {

    /** pulp's orphan_protection_time bound (0..2^32-1 minutes). */
    private static final long MAX_PROTECTION = 4294967295L;

    private final DomainAccess access;
    private final Jobs jobs;

    public OrphanResource(DomainAccess access, Jobs jobs) {
        this.access = access;
        this.jobs = jobs;
    }

    @APIResponse(responseCode = "202", description = "La limpieza la hace una tarea.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = AsyncOperationResponse.class)))
    @Operation(operationId = "cleanupOrphans", summary = "Borra los archivos del dominio que ya nada referencia")
    @POST
    @Transactional
    public Response cleanup(@PathParam("domain") String domain, OrphansCleanupRepresentation request) {
        UUID domainId = access.idOf(domain);
        DomainScope scope = access.enter(domainId);
        Long protection = request == null ? null : request.orphanProtectionTime();
        if (protection != null && (protection < 0 || protection > MAX_PROTECTION)) {
            throw ApiException.field("orphan_protection_time", "Debe estar entre 0 y " + MAX_PROTECTION + ".");
        }
        Map<String, Object> args = new HashMap<>();
        if (protection != null) {
            args.put("orphan_protection_time", protection);
        }
        // pulp reserves "pdrn:<domain>:orphans": one cleanup per domain at a time
        JobModel task = jobs.enqueue(scope, OrphanCleanupJob.NAME, 3, args, List.of("pdrn:" + domainId + ":orphans"), null);
        return TaskResource.accepted(domain, task);
    }
}
