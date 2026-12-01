package io.github.projectopenubl.xhandler.resources;

import io.github.projectopenubl.xhandler.managers.ObjectRolesManager;
import io.github.projectopenubl.xhandler.representations.idm.NestedRoleRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.ObjectRolesRepresentation;
import io.github.projectopenubl.xhandler.security.Permission.Model;
import io.github.projectopenubl.xhandler.representations.idm.MyPermissionsRepresentation;
import io.github.projectopenubl.xhandler.jobs.JobStore;
import io.github.projectopenubl.xhandler.jobs.Jobs;
import io.github.projectopenubl.xhandler.security.Rbac;
import io.github.projectopenubl.xhandler.jobs.handlers.TaskPurge;
import io.github.projectopenubl.xhandler.models.JobModel;
import io.github.projectopenubl.xhandler.models.JobProvider;
import io.github.projectopenubl.xhandler.models.TaskFilter;
import io.github.projectopenubl.xhandler.models.utils.ModelToRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.AsyncOperationResponse;
import io.github.projectopenubl.xhandler.representations.idm.PageRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.TaskRepresentation;
import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import io.github.projectopenubl.xhandler.security.DomainAccess;
import io.github.projectopenubl.xhandler.security.DomainScope;
import io.github.projectopenubl.xhandler.security.Permission;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Response;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;

/**
 * A domain's tasks, as pulpcore's TaskViewSet (DESIGN.md §10): the list with pulp's filters, the
 * task, cancel by {@code PATCH {"state": "canceled"}}, delete of finished tasks and purge.
 */
@Path("/{domain}/api/v1/tasks")
public class TaskResource {

    static final Set<String> FINAL_STATES = Set.of("skipped", "completed", "failed", "canceled");

    private final DomainAccess access;
    private final Jobs jobs;
    private final JobProvider jobProvider;
    private final ModelToRepresentation modelToRepresentation;
    private final Rbac rbac;
    private final ObjectRolesManager objectRoles;

    public TaskResource(DomainAccess access, Jobs jobs, JobProvider jobProvider, ModelToRepresentation modelToRepresentation, Rbac rbac,
            ObjectRolesManager objectRoles) {
        this.objectRoles = objectRoles;
        this.rbac = rbac;
        this.access = access;
        this.jobs = jobs;
        this.jobProvider = jobProvider;
        this.modelToRepresentation = modelToRepresentation;
    }

    @Operation(operationId = "listTasks")
    @GET
    @Transactional
    public PageRepresentation<TaskRepresentation> list(
            @PathParam("domain") String domain,
            @QueryParam("xh_id__in") String idIn,
            @QueryParam("prn__in") String prnIn,
            @QueryParam("state") String state,
            @QueryParam("state__in") String stateIn,
            @QueryParam("state__ne") String stateNe,
            @QueryParam("name") String name,
            @QueryParam("name__contains") String nameContains,
            @QueryParam("name__in") String nameIn,
            @QueryParam("name__ne") String nameNe,
            @QueryParam("logging_cid") String loggingCid,
            @QueryParam("logging_cid__contains") String loggingCidContains,
            @QueryParam("xh_created__lt") String createdLt,
            @QueryParam("xh_created__lte") String createdLte,
            @QueryParam("xh_created__gt") String createdGt,
            @QueryParam("xh_created__gte") String createdGte,
            @QueryParam("started_at__lt") String startedLt,
            @QueryParam("started_at__lte") String startedLte,
            @QueryParam("started_at__gt") String startedGt,
            @QueryParam("started_at__gte") String startedGte,
            @QueryParam("finished_at__lt") String finishedLt,
            @QueryParam("finished_at__lte") String finishedLte,
            @QueryParam("finished_at__gt") String finishedGt,
            @QueryParam("finished_at__gte") String finishedGte,
            @QueryParam("unblocked_at__lt") String unblockedLt,
            @QueryParam("unblocked_at__lte") String unblockedLte,
            @QueryParam("unblocked_at__gt") String unblockedGt,
            @QueryParam("unblocked_at__gte") String unblockedGte,
            @QueryParam("reserved_resources") String reserved,
            @QueryParam("reserved_resources__in") String reservedIn,
            @QueryParam("exclusive_resources") String exclusive,
            @QueryParam("exclusive_resources__in") String exclusiveIn,
            @QueryParam("shared_resources") String shared,
            @QueryParam("shared_resources__in") String sharedIn,
            @QueryParam("created_resources") String createdResource,
            @QueryParam("xh_href__in") String hrefIn,
            @QueryParam("parent_task") String parentTask,
            @QueryParam("child_tasks") String childTask,
            @Parameter(description = "Obsoleto, como en pulpcore: siempre una lista vacía.") @QueryParam("worker") String worker,
            @QueryParam("q") String q,
            @QueryParam("ordering") String ordering,
            @QueryParam("limit") Integer limit,
            @QueryParam("offset") Integer offset) {
        DomainScope scope = access.enter(domain);
        List<UUID> ids = new ArrayList<>(uuids("xh_id__in", idIn));
        for (String prn : csv(prnIn)) {
            ids.add(taskIdOfPrn(prn));
        }
        for (String href : csv(hrefIn)) {
            ids.add(taskIdOfHref("xh_href__in", href));
        }
        if (worker != null) {
            // pulp's deprecated worker filter answers nothing
            return PageRepresentation.of(List.of(), 0, PageRepresentation.limit(limit), PageRepresentation.offset(offset));
        }
        // pulp's queryset scoping: every task with view_task on the model or the domain, else those
        // with it on the object
        Rbac.Scope visible = rbac.scope(Permission.VIEW_TASK, scope.domainId());
        if (!visible.all()) {
            ids = ids.isEmpty() ? new ArrayList<>(visible.ids()) : new ArrayList<>(ids.stream().filter(visible.ids()::contains).toList());
            if (ids.isEmpty()) {
                return PageRepresentation.of(List.of(), 0, PageRepresentation.limit(limit), PageRepresentation.offset(offset));
            }
        }
        List<TaskFilter.Bound> bounds = new ArrayList<>();
        bound(bounds, "created_at", "xh_created", createdLt, createdLte, createdGt, createdGte);
        bound(bounds, "started_at", "started_at", startedLt, startedLte, startedGt, startedGte);
        bound(bounds, "finished_at", "finished_at", finishedLt, finishedLte, finishedGt, finishedGte);
        bound(bounds, "unblocked_at", "unblocked_at", unblockedLt, unblockedLte, unblockedGt, unblockedGte);
        TaskFilter filter = new TaskFilter(ids, join(state, stateIn), csv(stateNe), join(name, nameIn), nameContains, csv(nameNe), loggingCid,
                loggingCidContains, bounds, join(reserved, reservedIn), join(exclusive, exclusiveIn), join(shared, sharedIn), createdResource,
                csv(ordering).stream().map(TaskResource::orderingColumn).toList(),
                parentTask == null ? null : taskIdOfHref("parent_task", parentTask),
                childTask == null ? null : taskIdOfHref("child_tasks", childTask),
                q == null || q.isBlank() ? null : io.github.projectopenubl.xhandler.resources.BaseFilters.of(null, null, null, q, null));
        int size = PageRepresentation.limit(limit);
        int from = PageRepresentation.offset(offset);
        List<JobModel> page = jobProvider.searchTasks(filter, from, size);
        Map<UUID, List<UUID>> children = jobProvider.getChildTasks(page.stream().map(JobModel::getId).toList());
        return PageRepresentation.of(page.stream()
                .map(t -> modelToRepresentation.toRepresentation(t, domain, children.getOrDefault(t.getId(), List.of()))).toList(),
                jobProvider.countTasks(filter), size, from);
    }

    @Operation(operationId = "getTask")
    @GET
    @Path("/{taskId}")
    @Transactional
    public TaskRepresentation get(@PathParam("domain") String domain, @PathParam("taskId") UUID taskId) {
        DomainScope scope = access.enter(domain);
        JobModel task = task(taskId);
        if (!rbac.scope(Permission.VIEW_TASK, scope.domainId()).allows(taskId)) {
            throw ApiException.notFound();
        }
        return view(domain, task);
    }

    /** pulpcore's task cancel: only {@code {"state": "canceled"}}; 200 once canceling or canceled, else 409 with the task. */
    @APIResponse(responseCode = "200", description = "La tarea, cancelándose o cancelada.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = TaskRepresentation.class)))
    @APIResponse(responseCode = "409", description = "La tarea ya terminó o no se puede cancelar; responde la tarea.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = TaskRepresentation.class)))
    @Operation(operationId = "cancelTask")
    @PATCH
    @Path("/{taskId}")
    @Transactional
    public Response cancel(@PathParam("domain") String domain, @PathParam("taskId") UUID taskId, TaskCancelRequest request) {
        access.enter(domain);
        if (request == null || !"canceled".equals(request.state())) {
            throw ApiException.field("state", "El único estado que se puede asignar es 'canceled'.");
        }
        JobModel task = task(taskId);
        // SUNAT attempts are controlled through the document (hold/release), never canceled
        if (FINAL_STATES.contains(task.getState()) || "document.attempt".equals(task.getName())) {
            return Response.status(409).entity(view(domain, task)).build();
        }
        jobs.cancel(taskId);
        jobProvider.refresh(task);
        String state = task.getState();
        return Response.status("canceling".equals(state) || "canceled".equals(state) ? 200 : 409).entity(view(domain, task)).build();
    }

    /** pulpcore's task delete: a finished task only (409 otherwise). */
    @APIResponse(responseCode = "204", description = "Tarea eliminada.")
    @APIResponse(responseCode = "409", description = "La tarea aún no termina.")
    @Operation(operationId = "deleteTask")
    @DELETE
    @Path("/{taskId}")
    @Transactional
    public Response delete(@PathParam("domain") String domain, @PathParam("taskId") UUID taskId) {
        access.enter(domain);
        JobModel task = task(taskId);
        if (!FINAL_STATES.contains(task.getState())) {
            return Response.status(409).build();
        }
        jobProvider.delete(task);
        return Response.noContent().build();
    }

    /**
     * pulpcore's task purge: a task deletes the domain's finished tasks older than {@code
     * finished_before} that the caller may delete ({@code delete_task}: global, in the domain or on
     * the task itself).
     */
    @APIResponse(responseCode = "202", description = "Purga despachada.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = AsyncOperationResponse.class)))
    @Operation(operationId = "purgeTasks")
    @POST
    @Path("/purge")
    @Transactional
    public Response purge(@PathParam("domain") String domain, TaskPurgeRequest request) {
        DomainScope scope = access.enter(domain);
        Instant before = request == null || request.finishedBefore() == null ? Instant.now().minusSeconds(30L * 24 * 3600)
                : instant("finished_before", request.finishedBefore());
        List<String> states = request == null || request.states() == null || request.states().isEmpty()
                ? List.of("completed") : request.states();
        for (String s : states) {
            if (!FINAL_STATES.contains(s)) {
                throw ApiException.field("states", "Solo se purgan tareas terminadas: " + String.join(", ", FINAL_STATES) + ".");
            }
        }
        // As pulp's purge, the task deletes only what its dispatcher may delete (delete_task)
        Map<String, Object> args = new java.util.HashMap<>();
        args.put("finished_before", before.toString());
        args.put("states", states);
        if (scope.actor().userId() != null) {
            args.put("user_id", scope.actor().userId().toString());
        }
        args.put("superuser", rbac.isSuperuser());
        JobModel task = jobs.dispatch(scope, TaskPurge.NAME, 4, args, List.of(), List.of(), null);
        return accepted(domain, task);
    }

    /** pulpcore's OperationPostponedResponse for a task dispatched in {@code domain}. */
    public static Response accepted(String domain, JobModel task) {
        return Response.status(202).entity(new AsyncOperationResponse(ApiPaths.taskHref(domain, task.getId()))).build();
    }

    public record TaskCancelRequest(String state) {}

    public record TaskPurgeRequest(String finishedBefore, List<String> states) {}

    private TaskRepresentation view(String domain, JobModel task) {
        return modelToRepresentation.toRepresentation(task, domain,
                jobProvider.getChildTasks(List.of(task.getId())).getOrDefault(task.getId(), List.of()));
    }

    // pulpcore's RolesMixin: who holds which role on this object

    @Operation(operationId = "taskListRoles")
    @GET
    @Path("/{taskId}/list_roles")
    @Transactional
    public ObjectRolesRepresentation listObjectRoles(@PathParam("domain") String domain, @PathParam("taskId") UUID taskId) {
        access.enter(domain);
        task(taskId);
        return objectRoles.list(Model.TASK, taskId);
    }

    @APIResponse(responseCode = "201", description = "Rol asignado sobre el objeto (el cuerpo recibido).",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = NestedRoleRepresentation.class)))
    @APIResponse(responseCode = "400", description = "Rol, usuario o grupo desconocido, rol sin permisos sobre este tipo, o ya asignado.",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "taskAddRole")
    @POST
    @Path("/{taskId}/add_role")
    @Transactional
    public Response addObjectRole(@PathParam("domain") String domain, @PathParam("taskId") UUID taskId, NestedRoleRepresentation request) {
        access.enter(domain);
        task(taskId);
        return Response.status(201).entity(objectRoles.add(Model.TASK, taskId, request)).build();
    }

    @APIResponse(responseCode = "201", description = "Rol quitado del objeto (el cuerpo recibido).",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = NestedRoleRepresentation.class)))
    @APIResponse(responseCode = "400", description = "Rol, usuario o grupo desconocido, o no asignado.",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "taskRemoveRole")
    @POST
    @Path("/{taskId}/remove_role")
    @Transactional
    public Response removeObjectRole(@PathParam("domain") String domain, @PathParam("taskId") UUID taskId, NestedRoleRepresentation request) {
        access.enter(domain);
        task(taskId);
        return Response.status(201).entity(objectRoles.remove(Model.TASK, taskId, request)).build();
    }

    /** pulp's {@code my_permissions}: the caller's object-level permissions on the task. */
    @Operation(operationId = "getMyTaskPermissions")
    @GET
    @Path("/{taskId}/my_permissions")
    @Transactional
    public MyPermissionsRepresentation myPermissions(@PathParam("domain") String domain, @PathParam("taskId") UUID taskId) {
        access.enter(domain);
        task(taskId);
        return new MyPermissionsRepresentation(List.copyOf(rbac.objectPermissions(Model.TASK, taskId)));
    }

    private JobModel task(UUID id) {
        return jobProvider.getJob(id).orElseThrow(ApiException::notFound);
    }

    private static String orderingColumn(String term) {
        boolean desc = term.startsWith("-");
        String field = desc ? term.substring(1) : term;
        String column = switch (field) {
            case "xh_created" -> "created_at";
            case "xh_last_updated" -> "updated_at";
            default -> field;
        };
        return (desc ? "-" : "") + column;
    }

    /** A task's href (or PRN): the id is its last path segment. */
    private static UUID taskIdOfHref(String field, String href) {
        if (href.startsWith("prn:")) {
            return taskIdOfPrn(href);
        }
        String path = href.endsWith("/") ? href.substring(0, href.length() - 1) : href;
        return uuid(field, path.substring(path.lastIndexOf('/') + 1));
    }

    private static UUID taskIdOfPrn(String prn) {
        String prefix = io.github.projectopenubl.xhandler.utils.Prn.task(new UUID(0, 0)).replace(new UUID(0, 0).toString(), "");
        if (!prn.startsWith(prefix)) {
            throw ApiException.field("prn__in", "PRN de tarea inválido: " + prn);
        }
        return uuid("prn__in", prn.substring(prefix.length()));
    }

    private static void bound(List<TaskFilter.Bound> bounds, String column, String field, String lt, String lte, String gt, String gte) {
        if (lt != null) bounds.add(new TaskFilter.Bound(column, "<", instant(field + "__lt", lt)));
        if (lte != null) bounds.add(new TaskFilter.Bound(column, "<=", instant(field + "__lte", lte)));
        if (gt != null) bounds.add(new TaskFilter.Bound(column, ">", instant(field + "__gt", gt)));
        if (gte != null) bounds.add(new TaskFilter.Bound(column, ">=", instant(field + "__gte", gte)));
    }

    private static Instant instant(String field, String value) {
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException e) {
            throw ApiException.field(field, "Fecha y hora inválida (ISO 8601): " + value);
        }
    }

    private static List<UUID> uuids(String field, String csv) {
        return csv(csv).stream().map(v -> uuid(field, v)).toList();
    }

    private static UUID uuid(String field, String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            throw ApiException.field(field, "Identificador inválido: " + value);
        }
    }

    private static List<String> join(String one, String many) {
        List<String> all = new ArrayList<>(csv(many));
        if (one != null && !one.isBlank()) {
            all.add(one);
        }
        return all;
    }

    private static List<String> csv(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        return Arrays.stream(value.split(",")).map(String::trim).filter(v -> !v.isEmpty()).toList();
    }
}
