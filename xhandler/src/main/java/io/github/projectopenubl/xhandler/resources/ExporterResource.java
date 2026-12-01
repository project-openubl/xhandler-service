package io.github.projectopenubl.xhandler.resources;

import io.github.projectopenubl.xhandler.files.FileStore;
import io.github.projectopenubl.xhandler.jobs.Jobs;
import io.github.projectopenubl.xhandler.jobs.handlers.DomainExportJob;
import io.github.projectopenubl.xhandler.jobs.handlers.ExporterDeleteJob;
import io.github.projectopenubl.xhandler.jobs.handlers.ExporterUpdateJob;
import io.github.projectopenubl.xhandler.managers.AuditManager;
import io.github.projectopenubl.xhandler.models.ExporterProvider;
import io.github.projectopenubl.xhandler.models.JobModel;
import io.github.projectopenubl.xhandler.representations.idm.AsyncOperationResponse;
import io.github.projectopenubl.xhandler.representations.idm.ExportPartRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.ExportRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.ExporterRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.ExporterRequestRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.PageRepresentation;
import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import io.github.projectopenubl.xhandler.security.DomainAccess;
import io.github.projectopenubl.xhandler.security.DomainScope;
import io.github.projectopenubl.xhandler.utils.Ids;
import io.github.projectopenubl.xhandler.utils.Prn;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Response;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.enums.SchemaType;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * A domain's exporters and their exports, as pulpcore's exporters ({@code exporters/core/pulp/}):
 * {@code exporters/xhandler/domain/}. An exporter is created at once and renamed or deleted by a
 * task; each export is built by a task holding the exporter (XML, CDR, PDF and metadata of every
 * document plus the receptions, in parts of at most {@link DomainExportJob#PART_DOCUMENTS}
 * documents and an index) and its files are downloaded by name. Superuser-only, as pulpcore's
 * exporters (no access policy).
 */
@Path("/{domain}/api/v1/exporters/xhandler/domain")
public class ExporterResource {

    private static final int MAX_NAME = 255;

    private final DomainAccess access;
    private final ExporterProvider exporters;
    private final Jobs jobs;
    private final FileStore files;
    private final AuditManager auditor;

    public ExporterResource(DomainAccess access, ExporterProvider exporters, Jobs jobs, FileStore files, AuditManager auditor) {
        this.access = access;
        this.exporters = exporters;
        this.jobs = jobs;
        this.files = files;
        this.auditor = auditor;
    }

    @Operation(operationId = "listDomainExporters")
    @GET
    @Transactional
    public PageRepresentation<ExporterRepresentation> list(@PathParam("domain") String domain, @QueryParam("name") String name,
            @QueryParam("name__iexact") String nameIexact, @QueryParam("name__in") String nameIn, @QueryParam("name__contains") String nameContains,
            @QueryParam("name__icontains") String nameIcontains, @QueryParam("name__startswith") String nameStartswith,
            @QueryParam("name__istartswith") String nameIstartswith, @QueryParam("name__regex") String nameRegex,
            @QueryParam("name__iregex") String nameIregex, @QueryParam("xh_id__in") String ids, @QueryParam("prn__in") String prns,
            @QueryParam("xh_href__in") String hrefs, @QueryParam("q") String q, @QueryParam("ordering") String ordering,
            @QueryParam("limit") Integer limit, @QueryParam("offset") Integer offset) {
        access.enter(access.idOf(domain));
        Map<String, String> filters = new LinkedHashMap<>();
        filters.put("name", name);
        filters.put("name__iexact", nameIexact);
        filters.put("name__in", nameIn);
        filters.put("name__contains", nameContains);
        filters.put("name__icontains", nameIcontains);
        filters.put("name__startswith", nameStartswith);
        filters.put("name__istartswith", nameIstartswith);
        filters.put("name__regex", nameRegex);
        filters.put("name__iregex", nameIregex);
        filters.put("xh_id__in", ids);
        filters.put("prn__in", prns);
        filters.put("xh_href__in", hrefs);
        filters.put("q", q);
        int size = PageRepresentation.limit(limit);
        int from = PageRepresentation.offset(offset);
        List<ExporterRepresentation> items = exporters.list(filters, ordering, size, from).stream().map(e -> view(domain, e)).toList();
        return PageRepresentation.of(items, exporters.count(filters), size, from);
    }

    @APIResponse(responseCode = "201", description = "Exportador creado.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ExporterRepresentation.class)))
    @Operation(operationId = "createDomainExporter")
    @POST
    @Transactional
    public Response create(@PathParam("domain") String domain, ExporterRequestRepresentation request) {
        UUID domainId = access.idOf(domain);
        DomainScope scope = access.enter(domainId);
        String name = checkName(request == null ? null : request.name());
        UUID id = Ids.newId();
        if (!exporters.add(id, domainId, name)) {
            throw nameTaken();
        }
        auditor.record(scope, "exporter.created", "exporter", id, Map.of("name", name));
        return Response.status(201).entity(view(domain, exporters.get(id).orElseThrow())).build();
    }

    @Operation(operationId = "getDomainExporter")
    @GET
    @Path("/{exporterId}")
    @Transactional
    public ExporterRepresentation get(@PathParam("domain") String domain, @PathParam("exporterId") UUID exporterId) {
        access.enter(access.idOf(domain));
        return view(domain, exporter(exporterId));
    }

    @APIResponse(responseCode = "200", description = "Nada que cambiar: el exportador.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ExporterRepresentation.class)))
    @APIResponse(responseCode = "202", description = "Lo renombra una tarea.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = AsyncOperationResponse.class)))
    @Operation(operationId = "updateDomainExporter")
    @PUT
    @Path("/{exporterId}")
    @Transactional
    public Response update(@PathParam("domain") String domain, @PathParam("exporterId") UUID exporterId, ExporterRequestRepresentation request) {
        return rename(domain, exporterId, checkName(request == null ? null : request.name()));
    }

    @APIResponse(responseCode = "200", description = "Nada que cambiar: el exportador.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ExporterRepresentation.class)))
    @APIResponse(responseCode = "202", description = "Lo renombra una tarea.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = AsyncOperationResponse.class)))
    @Operation(operationId = "partialUpdateDomainExporter")
    @PATCH
    @Path("/{exporterId}")
    @Transactional
    public Response partialUpdate(@PathParam("domain") String domain, @PathParam("exporterId") UUID exporterId,
            ExporterRequestRepresentation request) {
        String name = request == null || request.name() == null ? null : checkName(request.name());
        return rename(domain, exporterId, name);
    }

    @APIResponse(responseCode = "202", description = "Lo elimina una tarea.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = AsyncOperationResponse.class)))
    @Operation(operationId = "deleteDomainExporter")
    @DELETE
    @Path("/{exporterId}")
    @Transactional
    public Response delete(@PathParam("domain") String domain, @PathParam("exporterId") UUID exporterId) {
        DomainScope scope = access.enter(access.idOf(domain));
        exporter(exporterId);
        JobModel task = jobs.enqueue(scope, ExporterDeleteJob.NAME, 2, Map.of("exporter_id", exporterId.toString()),
                List.of(Prn.of("exporter", exporterId)), null);
        auditor.record(scope, "exporter.deleted", "exporter", exporterId);
        return TaskResource.accepted(domain, task);
    }

    @Operation(operationId = "listDomainExports")
    @GET
    @Path("/{exporterId}/exports")
    @Transactional
    public PageRepresentation<ExportRepresentation> exports(@PathParam("domain") String domain, @PathParam("exporterId") UUID exporterId,
            @QueryParam("xh_id__in") String ids, @QueryParam("prn__in") String prns, @QueryParam("xh_href__in") String hrefs,
            @QueryParam("q") String q,
            @QueryParam("ordering") String ordering, @QueryParam("limit") Integer limit, @QueryParam("offset") Integer offset) {
        UUID domainId = access.idOf(domain);
        access.enter(domainId);
        exporter(exporterId);
        io.github.projectopenubl.xhandler.models.jpa.filters.ListQuery query = BaseFilters.of(ids, prns, hrefs, q, ordering);
        int size = PageRepresentation.limit(limit);
        int from = PageRepresentation.offset(offset);
        List<ExportRepresentation> items = exporters.listExports(exporterId, query, size, from).stream()
                .map(e -> view(domain, domainId, e)).toList();
        return PageRepresentation.of(items, exporters.countExports(exporterId, query), size, from);
    }

    @APIResponse(responseCode = "202", description = "Exportación solicitada; la genera una tarea (sus created_resources nombran la exportación).",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = AsyncOperationResponse.class)))
    @Operation(operationId = "createDomainExport", summary = "Exporta todo el dominio: comprobantes (XML, CDR, PDF y datos) y recepciones")
    @POST
    @Path("/{exporterId}/exports")
    @Transactional
    public Response export(@PathParam("domain") String domain, @PathParam("exporterId") UUID exporterId) {
        UUID domainId = access.idOf(domain);
        DomainScope scope = access.enter(domainId);
        exporter(exporterId);
        UUID id = Ids.newId();
        exporters.addExport(id, domainId, exporterId, scope.actor().auditName());
        JobModel task = jobs.enqueue(scope, DomainExportJob.NAME, 4, Map.of("export_id", id.toString()), List.of(Prn.of("exporter", exporterId)), null);
        exporters.setExportTask(id, task.getId());
        task.setCreatedResources(List.of(Map.of("href", exportHref(domain, exporterId, id), "prn", Prn.of("domainexport", id))));
        auditor.record(scope, "domain.export_requested", "domain", domainId, Map.of());
        return TaskResource.accepted(domain, task);
    }

    @Operation(operationId = "getDomainExport")
    @GET
    @Path("/{exporterId}/exports/{exportId}")
    @Transactional
    public ExportRepresentation getExport(@PathParam("domain") String domain, @PathParam("exporterId") UUID exporterId,
            @PathParam("exportId") UUID exportId) {
        UUID domainId = access.idOf(domain);
        access.enter(domainId);
        return view(domain, domainId, exporters.getExport(exporterId, exportId).orElseThrow(ApiException::notFound));
    }

    @APIResponse(responseCode = "204", description = "Exportación eliminada (sus archivos quedan huérfanos).")
    @Operation(operationId = "deleteDomainExport")
    @DELETE
    @Path("/{exporterId}/exports/{exportId}")
    @Transactional
    public Response deleteExport(@PathParam("domain") String domain, @PathParam("exporterId") UUID exporterId, @PathParam("exportId") UUID exportId) {
        DomainScope scope = access.enter(access.idOf(domain));
        if (!exporters.deleteExport(exporterId, exportId)) {
            throw ApiException.notFound();
        }
        auditor.record(scope, "domain.export_deleted", "domainexport", exportId);
        return Response.noContent().build();
    }

    @APIResponse(responseCode = "200", description = "El archivo de la exportación (ZIP).", content = {
            @Content(mediaType = "application/zip", schema = @Schema(type = SchemaType.STRING, format = "binary"))
    })
    @Operation(operationId = "downloadDomainExportFile")
    @GET
    @Path("/{exporterId}/exports/{exportId}/files/{fileName}")
    @Transactional
    public Response file(@PathParam("domain") String domain, @PathParam("exporterId") UUID exporterId, @PathParam("exportId") UUID exportId,
            @PathParam("fileName") String fileName) {
        UUID domainId = access.idOf(domain);
        DomainScope scope = access.enter(domainId);
        ExporterProvider.Export export = exporters.getExport(exporterId, exportId).orElseThrow(ApiException::notFound);
        Map<String, Object> part = parts(export.parts()).stream().filter(p -> fileName.equals(String.valueOf(p.get("name")))).findFirst()
                .orElseThrow(ApiException::notFound);
        auditor.record(scope, "domain.export_downloaded", "domain", domainId, Map.of("part", fileName));
        return Downloads.of(files, (String) part.get("ref"), "application/zip", fileName);
    }

    private Response rename(String domain, UUID exporterId, String name) {
        DomainScope scope = access.enter(access.idOf(domain));
        ExporterProvider.Exporter exporter = exporter(exporterId);
        if (name == null || name.equals(exporter.name())) {
            // Nothing to change: pulp's AsyncUpdateMixin answers the object
            return Response.ok(view(domain, exporter)).build();
        }
        if (exporters.list(Map.of("name", name), null, 1, 0).stream().anyMatch(e -> !e.id().equals(exporterId))) {
            throw nameTaken();
        }
        JobModel task = jobs.enqueue(scope, ExporterUpdateJob.NAME, 2, Map.of("exporter_id", exporterId.toString(), "name", name),
                List.of(Prn.of("exporter", exporterId)), null);
        return TaskResource.accepted(domain, task);
    }

    private ExporterProvider.Exporter exporter(UUID id) {
        return exporters.get(id).orElseThrow(ApiException::notFound);
    }

    private ExporterRepresentation view(String domain, ExporterProvider.Exporter e) {
        String last = exporters.lastExport(e.id()).map(x -> exportHref(domain, e.id(), x.id())).orElse(null);
        return new ExporterRepresentation(exporterHref(domain, e.id()), Prn.of("exporter", e.id()), e.createdAt(), e.updatedAt(), e.name(), last);
    }

    private static ExportRepresentation view(String domain, UUID domainId, ExporterProvider.Export e) {
        Map<String, ExportPartRepresentation> info = new LinkedHashMap<>();
        for (Map<String, Object> p : parts(e.parts())) {
            info.put(String.valueOf(p.get("name")), new ExportPartRepresentation(((Number) p.get("size")).longValue(),
                    p.get("documents") == null ? null : ((Number) p.get("documents")).intValue()));
        }
        return new ExportRepresentation(exportHref(domain, e.exporterId(), e.id()), Prn.of("domainexport", e.id()), e.createdAt(),
                e.taskId() == null ? null : ApiPaths.taskHref(domain, e.taskId()), List.of(ApiPaths.domainHref(domainId)), Map.of(), info);
    }

    static String exporterHref(String domain, UUID exporterId) {
        return ApiPaths.domainApi(domain) + "exporters/xhandler/domain/" + exporterId + "/";
    }

    static String exportHref(String domain, UUID exporterId, UUID exportId) {
        return exporterHref(domain, exporterId) + "exports/" + exportId + "/";
    }

    private static String checkName(String name) {
        if (name == null || name.isBlank()) {
            throw ApiException.field("name", "Este campo es obligatorio.");
        }
        if (name.length() > MAX_NAME) {
            throw ApiException.field("name", "Asegúrese de que este campo no tenga más de " + MAX_NAME + " caracteres.");
        }
        return name.strip();
    }

    private static ApiException nameTaken() {
        return ApiException.field("name", "Ya existe un exportador con este nombre.");
    }

    /** The parts as stored, with their storage keys ({@code ref}): only for downloads, never returned. */
    private static List<Map<String, Object>> parts(String parts) {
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
