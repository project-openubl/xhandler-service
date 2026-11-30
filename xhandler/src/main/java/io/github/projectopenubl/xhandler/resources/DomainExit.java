package io.github.projectopenubl.xhandler.resources;

import io.github.projectopenubl.xhandler.representations.idm.ExportRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.ExportPartRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.ExitRequestRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.ExitRepresentation;
import io.github.projectopenubl.xhandler.jobs.handlers.DomainExportJob;
import io.github.projectopenubl.xhandler.models.DomainExitProvider;
import io.github.projectopenubl.xhandler.models.DomainProvider;
import tools.jackson.databind.json.JsonMapper;

import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import io.github.projectopenubl.xhandler.utils.Ids;
import io.github.projectopenubl.xhandler.managers.AuditManager;
import io.github.projectopenubl.xhandler.models.JobModel;
import io.github.projectopenubl.xhandler.jobs.Jobs;
import io.github.projectopenubl.xhandler.files.FileStore;
import io.github.projectopenubl.xhandler.security.Permission;
import io.github.projectopenubl.xhandler.models.DomainModel;
import io.github.projectopenubl.xhandler.security.DomainAccess;
import io.github.projectopenubl.xhandler.security.DomainScope;
import jakarta.transaction.Transactional;
import jakarta.validation.Valid;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.core.Response;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.enums.SchemaType;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import tools.jackson.core.JacksonException;

/**
 * A domain leaving (DESIGN.md §13): a full export first — XML, CDR, PDF and metadata of every
 * document, plus the receptions — in parts of at most {@link Export#PART_DOCUMENTS} documents and
 * an index; then the exit itself, once no document waits for SUNAT and the export covers every
 * document. The domain becomes {@code exited}: its members can still read it (exports) but not
 * emit, and its data is deleted 2 years later (the processor's limit, DS
 * 016-2024-JUS art. 31.2) unless it bought the archive plan or a tax audit holds it.
 */
@Path("/api/v1/domains/{domain}")
public class DomainExit {

    private final DomainProvider domainProvider;




    static final Duration DELETE_AFTER = Duration.ofDays(730);

    private final DomainAccess access;
    private final DomainExitProvider exits;
    private final Jobs jobs;
    private final FileStore files;
    private final AuditManager auditor;

    public DomainExit(DomainAccess access, DomainExitProvider exits, Jobs jobs, FileStore files, AuditManager auditor, DomainProvider domainProvider) {
        this.domainProvider = domainProvider;
        this.access = access;
        this.exits = exits;
        this.jobs = jobs;
        this.files = files;
        this.auditor = auditor;
    }

    @APIResponse(responseCode = "202", description = "Exportación solicitada; la genera un trabajo.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ExportRepresentation.class)))
    @Operation(operationId = "createExport")
    @POST
    @Path("/exports")
    @Transactional
    public Response export(@PathParam("domain") String domainName) {
        UUID domainId = access.idOf(domainName);
        DomainScope scope = access.enter(domainId, Permission.EXPORT_DOMAIN);
        if (exits.hasPendingExport()) {
            throw ApiException.conflict("export_in_progress", "Ya hay una exportación en curso. Espere a que termine.");
        }
        UUID id = Ids.newId();
        exits.addExport(id, domainId, scope.actor().auditName());
        JobModel job = jobs.enqueue(scope, DomainExportJob.NAME, 4, Map.of("export_id", id.toString()), List.of("export:" + domainId), null);
        exits.setExportJob(id, job.getId());
        auditor.record(scope, "domain.export_requested", "domain", domainId, Map.of());
        return Response.status(202).entity(view(id)).build();
    }

    @Operation(operationId = "listExports")
    @GET
    @Path("/exports")
    @Transactional
    public List<ExportRepresentation> exports(@PathParam("domain") String domainName) {
        UUID domainId = access.idOf(domainName);
        access.enter(domainId, Permission.EXPORT_DOMAIN);
        // An export whose job died (a crashed worker) is failed, not pending forever
        exits.failInterruptedExports();
        List<UUID> ids = exits.getRecentExportIds();
        return ids.stream().map(this::view).toList();
    }

    @APIResponse(responseCode = "200", description = "La parte de la exportación (ZIP).", content = {
            @Content(mediaType = "application/zip", schema = @Schema(type = SchemaType.STRING, format = "binary"))
    })
    @Operation(operationId = "downloadExportPart")
    @GET
    @Path("/exports/{exportId}/parts/{index}")
    @Transactional
    public Response part(@PathParam("domain") String domainName, @PathParam("exportId") UUID exportId, @PathParam("index") int index) {
        UUID domainId = access.idOf(domainName);
        DomainScope scope = access.enter(domainId, Permission.EXPORT_DOMAIN);
        List<Map<String, Object>> parts = storedParts(exportId);
        if (index < 0 || index >= parts.size()) {
            throw ApiException.notFound();
        }
        Map<String, Object> part = parts.get(index);
        auditor.record(scope, "domain.export_downloaded", "domain", domainId, Map.of("part", String.valueOf(part.get("name"))));
        return Response.ok(files.get((String) part.get("ref"))).type("application/zip")
                .header("Content-Disposition", "attachment; filename=\"" + part.get("name") + "\"").build();
    }


    /**
     * Leaves the platform: the domain's name typed, no document waiting for SUNAT, and an
     * export from the last 30 days that is newer than every document.
     */
    @Operation(operationId = "exitDomain")
    @POST
    @Path("/exit")
    @Transactional
    public ExitRepresentation exit(@PathParam("domain") String domainName, @Valid ExitRequestRepresentation request) {
        UUID domainId = access.idOf(domainName);
        DomainScope scope = access.enter(domainId, Permission.DELETE_DOMAIN);
        DomainModel domain = domainProvider.getDomain(domainId).orElse(null);
        if (!"active".equals(domain.getStatus())) {
            throw ApiException.conflict("not_active", "El dominio no está activo.");
        }
        if (!domain.getName().equals(request.confirmName())) {
            throw ApiException.invalid("invalid_request", "Escriba el nombre exacto del dominio para confirmar.", null);
        }
        long open = exits.countOpenDocuments();
        if (open > 0) {
            throw ApiException.conflict("pending_documents",
                    "Hay " + open + " comprobantes esperando la respuesta de SUNAT. Salga cuando tengan respuesta definitiva.");
        }
        if (!exits.hasExportCoveringAllDocuments()) {
            throw ApiException.conflict("export_required",
                    "Descargue primero una exportación completa, posterior al último comprobante (de los últimos 30 días).");
        }
        Instant deleteAfter = domain.isArchivePlan() ? null : Instant.now().plus(DELETE_AFTER);
        exits.markExited(domainId, deleteAfter);
        auditor.record(scope, "domain.exit", "domain", domainId, Map.of("delete_after", String.valueOf(deleteAfter)));
        return new ExitRepresentation("exited", deleteAfter == null ? null : deleteAfter.toString());
    }

    ExportRepresentation view(UUID id) {
        DomainExitProvider.ExportRow r = exits.getExport(id).orElseThrow(ApiException::notFound);
        List<ExportPartRepresentation> parts = parse(r.parts()).stream()
                .map(p -> new ExportPartRepresentation(String.valueOf(p.get("name")), ((Number) p.get("size")).longValue(),
                        p.get("documents") == null ? null : ((Number) p.get("documents")).intValue()))
                .toList();
        return new ExportRepresentation(r.id(), r.status(), parts, r.documents(), r.detail(), String.valueOf(r.createdAt()),
                r.doneAt() == null ? null : String.valueOf(r.doneAt()));
    }

    /** The parts as stored, with their storage keys ({@code ref}): only for downloads, never returned. */
    private List<Map<String, Object>> storedParts(UUID id) {
        return parse(exits.getExportParts(id).orElseThrow(ApiException::notFound).parts());
    }

    private static List<Map<String, Object>> parse(String parts) {
        if (parts == null) {
            return List.of();
        }
        try {
            return JsonMapper.builderWithJackson2Defaults().build().readValue(parts, new tools.jackson.core.type.TypeReference<>() {});
        } catch (JacksonException e) {
            throw new IllegalStateException(e);
        }
    }


}
