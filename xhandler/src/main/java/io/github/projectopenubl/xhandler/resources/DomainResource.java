package io.github.projectopenubl.xhandler.resources;

import io.github.projectopenubl.xhandler.managers.ObjectRolesManager;
import io.github.projectopenubl.xhandler.representations.idm.NestedRoleRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.ObjectRolesRepresentation;
import io.github.projectopenubl.xhandler.jobs.JobStore;
import io.github.projectopenubl.xhandler.jobs.handlers.DomainDeletionJob;
import io.github.projectopenubl.xhandler.jobs.handlers.DomainMigrateJob;
import io.github.projectopenubl.xhandler.jobs.handlers.DomainUpdateJob;
import io.github.projectopenubl.xhandler.managers.AuditManager;
import io.github.projectopenubl.xhandler.managers.DomainStorageManager;
import io.github.projectopenubl.xhandler.models.DomainModel;
import io.github.projectopenubl.xhandler.models.DomainProvider;
import io.github.projectopenubl.xhandler.models.MembershipProvider;
import io.github.projectopenubl.xhandler.models.utils.ModelToRepresentation;
import io.github.projectopenubl.xhandler.models.utils.RepresentationToModel;
import io.github.projectopenubl.xhandler.representations.idm.AsyncOperationResponse;
import io.github.projectopenubl.xhandler.representations.idm.CreateDomainRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.DomainRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.MigrateDomainStorageRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.MyPermissionsRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.PageRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.PatchDomainRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.SetLabelRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.UnsetLabelRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.UpdateDomainRepresentation;
import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import io.github.projectopenubl.xhandler.security.Actor;
import io.github.projectopenubl.xhandler.security.CurrentActor;
import io.github.projectopenubl.xhandler.security.DomainAccess;
import io.github.projectopenubl.xhandler.security.DomainScope;
import io.github.projectopenubl.xhandler.security.DomainsConfig;
import io.github.projectopenubl.xhandler.security.Permission;
import io.github.projectopenubl.xhandler.security.Permission.Model;
import io.github.projectopenubl.xhandler.security.Rbac;
import io.github.projectopenubl.xhandler.security.policy.CreationHooks;
import io.github.projectopenubl.xhandler.utils.Constraints;
import io.github.projectopenubl.xhandler.utils.Ids;
import io.github.projectopenubl.xhandler.utils.Labels;
import io.github.projectopenubl.xhandler.utils.Prn;
import jakarta.persistence.PersistenceException;
import jakarta.transaction.Transactional;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter;
import org.eclipse.microprofile.openapi.annotations.parameters.RequestBody;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Domains, as pulpcore's DomainViewSet (viewsets/domain.py, DESIGN.md §6): listed from any domain's
 * prefix (the list ignores it) and scoped by {@code xhandler.view_domain}, addressed by pk; create is
 * synchronous, update and delete are tasks; {@code migrate} moves the request domain's files; labels
 * are set one by one. The default domain can't be updated, deleted or migrated.
 */
@Path("/{domain}/api/v1/domains")
@Produces(MediaType.APPLICATION_JSON)
public class DomainResource {

    private static final Pattern NAME = Pattern.compile("[-a-zA-Z0-9_]{1,50}");
    /** pulpcore's DomainSerializer.validate_name: these would clash with its paths. */
    private static final Set<String> RESERVED = Set.of("api", "content");

    private final RepresentationToModel representationToModel;
    private final ModelToRepresentation modelToRepresentation;
    private final CreationHooks creationHooks;
    private final DomainProvider domainProvider;
    private final MembershipProvider membership;
    private final CurrentActor currentActor;
    private final DomainAccess access;
    private final Rbac rbac;
    private final AuditManager auditor;
    private final JobStore jobStore;
    private final DomainStorageManager storage;
    private final ObjectMapper json;
    private final Validator validator;
    private final ObjectRolesManager objectRoles;

    public DomainResource(MembershipProvider membership, CurrentActor currentActor, DomainAccess access, Rbac rbac, AuditManager auditor,
            DomainProvider domainProvider, CreationHooks creationHooks, ModelToRepresentation modelToRepresentation,
            RepresentationToModel representationToModel, JobStore jobStore, DomainStorageManager storage, ObjectMapper json, Validator validator,
            ObjectRolesManager objectRoles) {
        this.objectRoles = objectRoles;
        this.membership = membership;
        this.currentActor = currentActor;
        this.access = access;
        this.rbac = rbac;
        this.auditor = auditor;
        this.domainProvider = domainProvider;
        this.creationHooks = creationHooks;
        this.modelToRepresentation = modelToRepresentation;
        this.representationToModel = representationToModel;
        this.jobStore = jobStore;
        this.storage = storage;
        this.json = json;
        this.validator = validator;
    }

    /**
     * Every domain the caller may view (pulp's queryset scoping by {@code xhandler.view_domain}),
     * whatever domain the path names, filtered as pulp's DomainFilter: name lookups, labels, ids,
     * hrefs, PRNs, {@code q}, and ordering (newest first by default).
     */
    @Operation(operationId = "listDomains")
    @GET
    @Transactional
    public PageRepresentation<DomainRepresentation> list(
            @QueryParam("name") String name,
            @QueryParam("name__iexact") String nameIexact,
            @Parameter(description = "Nombres separados por comas.") @QueryParam("name__in") String nameIn,
            @QueryParam("name__contains") String nameContains,
            @QueryParam("name__icontains") String nameIcontains,
            @QueryParam("name__startswith") String nameStartswith,
            @QueryParam("name__istartswith") String nameIstartswith,
            @QueryParam("name__regex") String nameRegex,
            @QueryParam("name__iregex") String nameIregex,
            @Parameter(description = "Filtro de etiquetas de pulpcore: `clave`, `!clave`, `clave=valor`, `clave!=valor`, `clave~texto`,"
                    + " separados por comas.") @QueryParam("xh_label_select") String labelSelect,
            @Parameter(description = "UUIDs separados por comas.") @QueryParam("xh_id__in") String idIn,
            @Parameter(description = "Rutas (o PRN) separadas por comas.") @QueryParam("xh_href__in") String hrefIn,
            @Parameter(description = "PRN separados por comas.") @QueryParam("prn__in") String prnIn,
            @Parameter(description = "Filtros combinados con NOT, AND y OR, como el `q` de pulpcore.") @QueryParam("q") String q,
            @Parameter(description = "`name`, `description`, `xh_created`, `xh_last_updated` o `pk`; con `-` delante, descendente.")
            @QueryParam("ordering") String ordering,
            @QueryParam("limit") Integer limit,
            @QueryParam("offset") Integer offset) {
        int size = PageRepresentation.limit(limit);
        int from = PageRepresentation.offset(offset);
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
        filters.put("xh_label_select", labelSelect);
        filters.put("xh_id__in", idIn);
        filters.put("xh_href__in", hrefIn);
        filters.put("prn__in", prnIn);
        filters.put("q", q);
        Rbac.Scope visible = rbac.scope(Permission.VIEW_DOMAIN, null);
        MembershipProvider.DomainSearch search = new MembershipProvider.DomainSearch(filters, ordering, visible.all(), visible.ids());
        List<DomainRepresentation> items = membership.searchDomains(search, from, size).stream()
                .map(r -> modelToRepresentation.toRepresentation(r, storage.view(r.id())))
                .toList();
        return PageRepresentation.of(items, membership.countDomains(search), size, from);
    }

    /**
     * Creates a domain, as pulpcore: the caller needs {@code xhandler.add_domain} (the locked role
     * {@code xhandler.domain_creator}) and is assigned {@code xhandler.domain_owner} on it; the
     * storage is validated by building the backend.
     */
    @APIResponse(responseCode = "201", description = "Dominio creado.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = DomainRepresentation.class)))
    @APIResponse(responseCode = "400", description = "Datos inválidos.",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "createDomain")
    @POST
    @Transactional
    public Response create(@RequestBody(required = true, content = @Content(mediaType = "application/json", schema = @Schema(implementation = CreateDomainRepresentation.class)))
            ObjectNode body) {
        CreateDomainRepresentation request = read(body, CreateDomainRepresentation.class);
        Actor actor = currentActor.get();
        if (actor.userId() == null) {
            throw ApiException.forbidden();
        }
        String name = checkName(request.name());
        Map<String, String> labels = Labels.validate(request.xhLabels());
        if (membership.getDomainIdByName(name).isPresent()) {
            throw nameTaken();
        }
        UUID domainId = Ids.newId();
        DomainStorageManager.Spec spec = storage.prepare(domainId, request.storageClass(), request.storageSettings(), Optional.empty());
        access.setDomain(domainId);
        DomainModel domain = domainProvider.newDomain(domainId);
        domain.setName(name);
        domain.setDescription(RepresentationToModel.description(request.description()));
        domain.setLabels(labels);
        domain.setRedirectToObjectStorage(request.redirectToObjectStorage() == null || request.redirectToObjectStorage());
        domain.setCreatedBy(actor.subject());
        domainProvider.persist(domain);
        flush();
        storage.apply(domainId, spec);
        // pulp's creation hook: the creator becomes the domain's owner
        creationHooks.afterCreate("domains", Model.DOMAIN, domainId);
        DomainScope scope = access.enter(domainId);
        auditor.record(scope, "domain.created", "domain", domainId, Map.of("name", name));
        domainProvider.refresh(domain);
        return Response.status(201).entity(modelToRepresentation.toRepresentation(domain, storage.view(domainId))).build();
    }

    @Operation(operationId = "getDomain")
    @GET
    @Path("/{pk}")
    @Transactional
    public DomainRepresentation get(@PathParam("pk") UUID pk) {
        DomainModel domain = visible(pk);
        return modelToRepresentation.toRepresentation(domain, storage.view(pk));
    }

    /**
     * The caller's permissions in the domain: global ones, those on the objects inside it and those
     * on the Domain object (pulp's domain policy names {@code my_permissions}; the UI gates a
     * domain's pages with it).
     */
    @Operation(operationId = "getMyDomainPermissions")
    @GET
    @Path("/{pk}/my_permissions")
    @Transactional
    public MyPermissionsRepresentation myPermissions(@PathParam("pk") UUID pk) {
        visible(pk);
        return new MyPermissionsRepresentation(List.copyOf(rbac.effectivePermissions(pk)));
    }

    /**
     * The caller's effective permissions in the request's domain (the path prefix), as {@code
     * migrate} acts on it: global ones, domain-level ones and those on the Domain object. Answers
     * for anyone, even without {@code view_domain} (a user with only domain-level roles works in a
     * domain they can't list, as in pulpcore), so the UI gates a domain's pages with it; an empty
     * list when the caller holds nothing there.
     */
    @Operation(operationId = "getRequestDomainPermissions")
    @GET
    @Path("/my_permissions")
    @Transactional
    public MyPermissionsRepresentation requestDomainPermissions(@PathParam("domain") String requestDomain) {
        UUID domainId = access.idOf(requestDomain);
        return new MyPermissionsRepresentation(List.copyOf(rbac.effectivePermissions(domainId)));
    }

    // pulpcore's RolesMixin: who holds which role on this object

    @Operation(operationId = "domainListRoles")
    @GET
    @Path("/{pk}/list_roles")
    @Transactional
    public ObjectRolesRepresentation listObjectRoles(@PathParam("pk") UUID pk) {
        existing(pk);
        return objectRoles.list(Model.DOMAIN, pk);
    }

    @APIResponse(responseCode = "201", description = "Rol asignado sobre el objeto (el cuerpo recibido).",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = NestedRoleRepresentation.class)))
    @APIResponse(responseCode = "400", description = "Rol, usuario o grupo desconocido, rol sin permisos sobre este tipo, o ya asignado.",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "domainAddRole")
    @POST
    @Path("/{pk}/add_role")
    @Transactional
    public Response addObjectRole(@PathParam("pk") UUID pk, NestedRoleRepresentation request) {
        existing(pk);
        return Response.status(201).entity(objectRoles.add(Model.DOMAIN, pk, request)).build();
    }

    @APIResponse(responseCode = "201", description = "Rol quitado del objeto (el cuerpo recibido).",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = NestedRoleRepresentation.class)))
    @APIResponse(responseCode = "400", description = "Rol, usuario o grupo desconocido, o no asignado.",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "domainRemoveRole")
    @POST
    @Path("/{pk}/remove_role")
    @Transactional
    public Response removeObjectRole(@PathParam("pk") UUID pk, NestedRoleRepresentation request) {
        existing(pk);
        return Response.status(201).entity(objectRoles.remove(Model.DOMAIN, pk, request)).build();
    }

    /** A domain that exists, for actions the access policy already allowed on it; else 404. */
    private void existing(UUID pk) {
        if (membership.getDomainName(pk).isEmpty()) {
            throw ApiException.notFound();
        }
    }

    /** A domain the caller may view, entered for row-level security; else 404 (pulp's queryset scoping). */
    private DomainModel visible(UUID pk) {
        if (!rbac.scope(Permission.VIEW_DOMAIN, null).allows(pk) || membership.getDomainName(pk).isEmpty()) {
            throw ApiException.notFound();
        }
        access.enter(pk);
        return domainProvider.getDomain(pk).orElseThrow(ApiException::notFound);
    }

    /**
     * Replaces the domain (pulp's AsyncUpdateMixin): the request validates (name, labels, storage
     * merged over the stored settings when the class is unchanged) and answers 202 with the task
     * that applies it, or 200 with the domain when nothing changes.
     */
    @APIResponse(responseCode = "200", description = "Nada que cambiar: el dominio, sin tarea.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = DomainRepresentation.class)))
    @APIResponse(responseCode = "202", description = "Actualización encargada a una tarea.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = AsyncOperationResponse.class)))
    @APIResponse(responseCode = "400", description = "Datos inválidos, o es el dominio predeterminado.",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "updateDomain")
    @PUT
    @Path("/{pk}")
    @Transactional
    public Response update(@PathParam("domain") String requestDomain, @PathParam("pk") UUID pk,
            @RequestBody(required = true, content = @Content(mediaType = "application/json", schema = @Schema(implementation = UpdateDomainRepresentation.class))) ObjectNode body) {
        UpdateDomainRepresentation request = read(body, UpdateDomainRepresentation.class);
        Map<String, Object> changes = new LinkedHashMap<>();
        changes.put("name", request.name());
        changes.put("description", RepresentationToModel.description(request.description()));
        changes.put("xh_labels", request.xhLabels() == null ? Map.of() : request.xhLabels());
        if (request.redirectToObjectStorage() != null) {
            changes.put("redirect_to_object_storage", request.redirectToObjectStorage());
        }
        return requestUpdate(requestDomain, pk, changes, request.storageClass(), request.storageSettings(), true);
    }

    /** Changes some of the domain (see {@link #update}). */
    @APIResponse(responseCode = "200", description = "Nada que cambiar: el dominio, sin tarea.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = DomainRepresentation.class)))
    @APIResponse(responseCode = "202", description = "Actualización encargada a una tarea.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = AsyncOperationResponse.class)))
    @APIResponse(responseCode = "400", description = "Datos inválidos, o es el dominio predeterminado.",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "partialUpdateDomain")
    @PATCH
    @Path("/{pk}")
    @Transactional
    public Response partialUpdate(@PathParam("domain") String requestDomain, @PathParam("pk") UUID pk,
            @RequestBody(required = true, content = @Content(mediaType = "application/json", schema = @Schema(implementation = PatchDomainRepresentation.class))) ObjectNode body) {
        PatchDomainRepresentation request = read(body, PatchDomainRepresentation.class);
        Map<String, Object> changes = new LinkedHashMap<>();
        if (request.name() != null) {
            changes.put("name", request.name());
        }
        if (body.has("description")) {
            changes.put("description", RepresentationToModel.description(request.description()));
        }
        if (request.xhLabels() != null) {
            changes.put("xh_labels", request.xhLabels());
        }
        if (request.redirectToObjectStorage() != null) {
            changes.put("redirect_to_object_storage", request.redirectToObjectStorage());
        }
        boolean storageGiven = request.storageClass() != null || request.storageSettings() != null;
        return requestUpdate(requestDomain, pk, changes, request.storageClass(), request.storageSettings(), storageGiven);
    }

    private Response requestUpdate(String requestDomain, UUID pk, Map<String, Object> changes, String storageClass,
            Map<String, Object> storageSettings, boolean storageGiven) {
        DomainModel domain = visible(pk);
        DomainScope scope = access.enter(pk);
        domain = domainProvider.getDomainForUpdate(pk).orElseThrow(ApiException::notFound);
        if (DomainsConfig.DEFAULT.equals(domain.getName())) {
            throw ApiException.list("El dominio predeterminado no se puede modificar.");
        }
        if (changes.containsKey("name")) {
            String name = checkName((String) changes.get("name"));
            if (membership.getDomainIdByName(name).filter(id -> !id.equals(pk)).isPresent()) {
                throw nameTaken();
            }
        }
        if (changes.containsKey("xh_labels")) {
            @SuppressWarnings("unchecked")
            Map<String, String> labels = (Map<String, String>) changes.get("xh_labels");
            Labels.validate(labels);
        }
        boolean storageChanged = false;
        if (storageGiven) {
            Optional<DomainStorageManager.Spec> current = storage.current(pk);
            DomainStorageManager.Spec spec = storage.prepare(pk, storageClass, storageSettings, current);
            storageChanged = current.map(c -> !c.equals(spec)).orElse(true);
            if (storageChanged) {
                // As pulp's update: only the settings change; moving the files is POST …/domains/migrate/
                changes.put("storage", storage.toArgs(pk, spec));
            }
        }
        if (!storageChanged && unchanged(domain, changes)) {
            // pulpcore's AsyncUpdateMixin: nothing to change answers the object, no task
            return Response.ok(modelToRepresentation.toRepresentation(domain, storage.view(pk))).build();
        }
        Response accepted = dispatch(requestDomain, pk, scope, DomainUpdateJob.NAME, 2, changes);
        auditor.record(scope, "domain.update_requested", "domain", pk, Map.of("fields", List.copyOf(changes.keySet())));
        return accepted;
    }

    /** Whether the requested changes leave the domain as it is. */
    private static boolean unchanged(DomainModel domain, Map<String, Object> changes) {
        for (Map.Entry<String, Object> change : changes.entrySet()) {
            Object current = switch (change.getKey()) {
                case "name" -> domain.getName();
                case "description" -> domain.getDescription();
                case "xh_labels" -> domain.getLabels() == null ? Map.of() : domain.getLabels();
                case "redirect_to_object_storage" -> domain.isRedirectToObjectStorage();
                default -> new Object();
            };
            if (!Objects.equals(current, change.getValue())) {
                return false;
            }
        }
        return true;
    }

    /**
     * pulpcore's dispatch for a domain operation: a task in the request's domain (usually the default
     * one, so a rename never moves it) reserving the target domain exclusively; 202
     * {@code {"task": href}}. A task in the domain being deleted would be among the rows it deletes,
     * so a deletion asked from that domain's own prefix runs in the default domain.
     */
    private Response dispatch(String requestDomain, UUID target, DomainScope scope, String name, int priority, Map<String, Object> args) {
        Map<String, Object> withTarget = new LinkedHashMap<>(args);
        withTarget.put("domain_id", target.toString());
        UUID requestDomainId = access.idOf(requestDomain);
        String taskDomain = requestDomain;
        if (requestDomainId.equals(target) && DomainDeletionJob.NAME.equals(name)) {
            taskDomain = DomainsConfig.DEFAULT;
            requestDomainId = access.idOf(DomainsConfig.DEFAULT);
        }
        UUID task = jobStore.dispatchIn(requestDomainId, name, priority, withTarget, List.of(Prn.domain(target)), null,
                scope.actor() == null ? null : scope.actor().userId());
        return Response.accepted(new AsyncOperationResponse(ApiPaths.taskHref(taskDomain, task))).build();
    }

    /** pulpcore's LabelsMixin.set_label: one label set to a value, at once; answers the label. */
    @APIResponse(responseCode = "201", description = "Etiqueta establecida.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = SetLabelRepresentation.class)))
    @Operation(operationId = "setDomainLabel")
    @POST
    @Path("/{pk}/set_label")
    @Transactional
    public Response setLabel(@PathParam("pk") UUID pk,
            @RequestBody(required = true, content = @Content(mediaType = "application/json", schema = @Schema(implementation = SetLabelRepresentation.class))) ObjectNode body) {
        SetLabelRepresentation request = read(body, SetLabelRepresentation.class);
        visible(pk);
        DomainScope scope = access.enter(pk);
        DomainModel domain = domainProvider.getDomainForUpdate(pk).orElseThrow(ApiException::notFound);
        Labels.validate(request.key(), request.value());
        Map<String, String> labels = new LinkedHashMap<>(domain.getLabels());
        labels.put(request.key(), request.value());
        domain.setLabels(labels);
        auditor.record(scope, "domain.updated", "domain", pk, Map.of("label", request.key()));
        return Response.status(201).entity(request).build();
    }

    /** pulpcore's LabelsMixin.unset_label: removes a label that is set; answers it with the value it had. */
    @APIResponse(responseCode = "201", description = "Etiqueta quitada.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = UnsetLabelRepresentation.class)))
    @APIResponse(responseCode = "400", description = "La etiqueta no está puesta.",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "unsetDomainLabel")
    @POST
    @Path("/{pk}/unset_label")
    @Transactional
    public Response unsetLabel(@PathParam("pk") UUID pk,
            @RequestBody(required = true, content = @Content(mediaType = "application/json", schema = @Schema(implementation = UnsetLabelRepresentation.class))) ObjectNode body) {
        UnsetLabelRepresentation request = read(body, UnsetLabelRepresentation.class);
        visible(pk);
        DomainScope scope = access.enter(pk);
        DomainModel domain = domainProvider.getDomainForUpdate(pk).orElseThrow(ApiException::notFound);
        if (!domain.getLabels().containsKey(request.key())) {
            throw ApiException.field("key", "La etiqueta '" + request.key() + "' no está puesta en el objeto.");
        }
        Map<String, String> labels = new LinkedHashMap<>(domain.getLabels());
        String value = labels.remove(request.key());
        domain.setLabels(labels);
        auditor.record(scope, "domain.updated", "domain", pk, Map.of("label", request.key()));
        return Response.status(201).entity(new UnsetLabelRepresentation(request.key(), value)).build();
    }

    /**
     * Deletes the domain, as pulpcore's AsyncRemoveMixin: always a task (exclusive on the domain),
     * which deletes its files and every row and fails with a protected-resource error
     * ({@code XH0029}) while companies remain, as pulp's PROTECT foreign keys.
     */
    @APIResponse(responseCode = "202", description = "La eliminación está encargada a una tarea.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = AsyncOperationResponse.class)))
    @APIResponse(responseCode = "400", description = "Es el dominio predeterminado.",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "deleteDomain")
    @DELETE
    @Path("/{pk}")
    @Transactional
    public Response delete(@PathParam("domain") String requestDomain, @PathParam("pk") UUID pk) {
        DomainModel domain = visible(pk);
        DomainScope scope = access.enter(pk);
        if (DomainsConfig.DEFAULT.equals(domain.getName())) {
            throw ApiException.list("El dominio predeterminado no se puede eliminar.");
        }
        auditor.record(scope, "domain.delete_requested", "domain", pk, Map.of("name", domain.getName()));
        return dispatch(requestDomain, pk, scope, DomainDeletionJob.NAME, 2, Map.of());
    }

    /**
     * Moves the request domain's files to another storage, as pulpcore's {@code POST
     * …/domains/migrate/} (DomainBackendMigratorSerializer): the request validates the target (and
     * tries it); a task, exclusive on the domain so its other tasks wait, copies every file and then
     * switches the domain's storage. The old files stay (as pulp's).
     */
    @APIResponse(responseCode = "202", description = "Migración encargada a una tarea.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = AsyncOperationResponse.class)))
    @APIResponse(responseCode = "400", description = "Almacenamiento inválido o inaccesible, o es el dominio predeterminado.",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "migrateDomainStorage")
    @POST
    @Path("/migrate")
    @Transactional
    public Response migrate(@PathParam("domain") String requestDomain,
            @RequestBody(required = true, content = @Content(mediaType = "application/json", schema = @Schema(implementation = MigrateDomainStorageRepresentation.class)))
            ObjectNode body) {
        MigrateDomainStorageRepresentation request = read(body, MigrateDomainStorageRepresentation.class);
        DomainScope scope = access.enter(requestDomain);
        UUID domainId = scope.domainId();
        if (DomainsConfig.DEFAULT.equals(requestDomain)) {
            throw ApiException.list("El dominio predeterminado no se puede migrar.");
        }
        DomainStorageManager.Spec spec = storage.prepare(domainId, request.storageClass(), request.storageSettings(), Optional.empty());
        auditor.record(scope, "domain.migrate_requested", "domain", domainId, Map.of("storage_class", spec.storageClass()));
        return dispatch(requestDomain, domainId, scope, DomainMigrateJob.NAME, 3, Map.of("storage", storage.toArgs(domainId, spec)));
    }

    /** A body as {@code type}, refusing fields it doesn't declare and validating it (pulp's serializer). */
    private <T extends Record> T read(ObjectNode body, Class<T> type) {
        @SuppressWarnings("unchecked")
        Map<String, Object> fields = json.convertValue(body, Map.class);
        KnownFields.check(fields, type);
        T value = json.treeToValue(body, type);
        Set<ConstraintViolation<T>> violations = validator.validate(value);
        if (!violations.isEmpty()) {
            throw new ConstraintViolationException(violations);
        }
        return value;
    }

    /** The name, or 400 if it isn't a slug of at most 50 characters or is reserved (pulpcore's rules). */
    static String checkName(String name) {
        if (name == null || !NAME.matcher(name).matches()) {
            throw ApiException.field("name", "El nombre del dominio solo puede tener letras, números, guiones y guiones bajos, hasta 50 caracteres.");
        }
        if (RESERVED.contains(name.toLowerCase(Locale.ROOT))) {
            throw ApiException.field("name", "El nombre no puede ser 'api' ni 'content'.");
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

    private static ApiException nameTaken() {
        return ApiException.field("name", "Ya existe un dominio con ese nombre.");
    }
}
