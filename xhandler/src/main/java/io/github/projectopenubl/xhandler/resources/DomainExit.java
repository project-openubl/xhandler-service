package io.github.projectopenubl.xhandler.resources;

import io.github.projectopenubl.xhandler.representations.idm.ExportRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.ExportPartRepresentation;
import io.github.projectopenubl.xhandler.jobs.handlers.DomainExportJob;
import io.github.projectopenubl.xhandler.models.DomainExitProvider;
import tools.jackson.databind.json.JsonMapper;

import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import io.github.projectopenubl.xhandler.utils.Ids;
import io.github.projectopenubl.xhandler.managers.AuditManager;
import io.github.projectopenubl.xhandler.models.JobModel;
import io.github.projectopenubl.xhandler.jobs.Jobs;
import io.github.projectopenubl.xhandler.files.FileStore;
import io.github.projectopenubl.xhandler.security.Permission;
import io.github.projectopenubl.xhandler.security.DomainAccess;
import io.github.projectopenubl.xhandler.security.DomainScope;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.core.Response;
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
 * A domain's full export (DESIGN.md §13): XML, CDR, PDF and metadata of every document, plus the
 * receptions, in parts of at most {@link Export#PART_DOCUMENTS} documents and an index, built by
 * a job and downloaded part by part.
 */
@Path("/{domain}/api/v1")
public class DomainExit {

    private final DomainAccess access;
    private final DomainExitProvider exits;
    private final Jobs jobs;
    private final FileStore files;
    private final AuditManager auditor;

    public DomainExit(DomainAccess access, DomainExitProvider exits, Jobs jobs, FileStore files, AuditManager auditor) {
        this.access = access;
        this.exits = exits;
        this.jobs = jobs;
        this.files = files;
        this.auditor = auditor;
    }

    @APIResponse(responseCode = "202", description = "Exportación solicitada; la genera una tarea (sus created_resources nombran la exportación).",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = io.github.projectopenubl.xhandler.representations.idm.AsyncOperationResponse.class)))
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
        job.setCreatedResources(List.of(Map.of("href", ApiPaths.domainApi(domainName) + "exports/" + id + "/",
                "prn", io.github.projectopenubl.xhandler.utils.Prn.of("domainexport", id))));
        auditor.record(scope, "domain.export_requested", "domain", domainId, Map.of());
        return TaskResource.accepted(domainName, job);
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
        return Downloads.of(files, (String) part.get("ref"), "application/zip", String.valueOf(part.get("name")));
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
