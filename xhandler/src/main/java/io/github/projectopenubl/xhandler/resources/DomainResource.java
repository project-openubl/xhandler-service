package io.github.projectopenubl.xhandler.resources;

import io.github.projectopenubl.xhandler.jobs.handlers.DomainMigrateJob;
import io.github.projectopenubl.xhandler.managers.DomainStorageManager;
import io.github.projectopenubl.xhandler.representations.idm.MigrateDomainStorageRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.StorageSettingsRepresentation;
import io.github.projectopenubl.xhandler.jobs.JobStore;
import io.github.projectopenubl.xhandler.jobs.Jobs;
import io.github.projectopenubl.xhandler.jobs.handlers.DomainDeletionJob;
import io.github.projectopenubl.xhandler.jobs.handlers.DomainUpdateJob;
import io.github.projectopenubl.xhandler.managers.AuditManager;
import io.github.projectopenubl.xhandler.models.CompanyProvider;
import io.github.projectopenubl.xhandler.models.DomainExitProvider;
import io.github.projectopenubl.xhandler.models.DomainModel;
import io.github.projectopenubl.xhandler.models.DomainProvider;
import io.github.projectopenubl.xhandler.models.JobModel;
import io.github.projectopenubl.xhandler.models.MembershipProvider;
import io.github.projectopenubl.xhandler.models.utils.ModelToRepresentation;
import io.github.projectopenubl.xhandler.models.utils.RepresentationToModel;
import io.github.projectopenubl.xhandler.representations.idm.CreateDomainRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.DomainRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.AsyncOperationResponse;
import io.github.projectopenubl.xhandler.representations.idm.PageRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.PatchDomainRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.SetLabelRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.StatusRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.UnsetLabelRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.UpdateDomainRepresentation;
import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import io.github.projectopenubl.xhandler.security.Actor;
import io.github.projectopenubl.xhandler.security.CurrentActor;
import io.github.projectopenubl.xhandler.security.DomainAccess;
import io.github.projectopenubl.xhandler.security.DomainScope;
import io.github.projectopenubl.xhandler.security.DomainsConfig;
import io.github.projectopenubl.xhandler.security.Rbac;
import io.github.projectopenubl.xhandler.security.Permission.Model;
import io.github.projectopenubl.xhandler.security.policy.CreationHooks;
import io.github.projectopenubl.xhandler.representations.idm.MyPermissionsRepresentation;
import io.github.projectopenubl.xhandler.security.LockedRole;
import io.github.projectopenubl.xhandler.security.Permission;
import io.github.projectopenubl.xhandler.utils.Constraints;
import io.github.projectopenubl.xhandler.utils.Ids;
import io.github.projectopenubl.xhandler.utils.Labels;
import jakarta.persistence.PersistenceException;
import jakarta.transaction.Transactional;
import jakarta.validation.Valid;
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
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;

/**
 * Domains, as pulpcore's DomainViewSet (DESIGN.md §6): the caller's domains, paged and filtered;
 * creating one needs {@code xhandler.add_domain}; updates and deletes are asynchronous; labels are
 * set one by one too; and every domain has its own status.
 */
@Path("/{domain}/api/v1")
@Produces(MediaType.APPLICATION_JSON)
public class DomainResource {

    private static final Pattern NAME = Pattern.compile("[-a-zA-Z0-9_]{1,50}");
    /** pulpcore's DomainSerializer.validate_name: these would clash with its paths. */
    private static final Set<String> RESERVED = Set.of("api", "content");
    private static final Set<String> ORDERINGS = Set.of("name", "created_at", "updated_at");

    private final RepresentationToModel representationToModel;
    private final ModelToRepresentation modelToRepresentation;
    private final CreationHooks creationHooks;
    private final DomainProvider domainProvider;
    private final MembershipProvider membership;
    private final CurrentActor currentActor;
    private final DomainAccess access;
    private final Rbac rbac;
    private final AuditManager auditor;
    private final CompanyProvider companyProvider;
    private final DomainExitProvider exits;
    private final JobStore jobStore;
    private final Jobs jobs;
    private final DomainsConfig domains;
    private final StatusResource status;
    private final DomainStorageManager storage;

    public DomainResource(MembershipProvider membership, CurrentActor currentActor, DomainAccess access, Rbac rbac, AuditManager auditor,
            DomainProvider domainProvider, CreationHooks creationHooks, ModelToRepresentation modelToRepresentation,
            RepresentationToModel representationToModel, CompanyProvider companyProvider, DomainExitProvider exits, JobStore jobStore,
            Jobs jobs, DomainsConfig domains, StatusResource status, DomainStorageManager storage) {
        this.storage = storage;
        this.membership = membership;
        this.currentActor = currentActor;
        this.access = access;
        this.rbac = rbac;
        this.auditor = auditor;
        this.domainProvider = domainProvider;
        this.creationHooks = creationHooks;
        this.modelToRepresentation = modelToRepresentation;
        this.representationToModel = representationToModel;
        this.companyProvider = companyProvider;
        this.exits = exits;
        this.jobStore = jobStore;
        this.jobs = jobs;
        this.domains = domains;
        this.status = status;
    }

    /**
     * The domains the caller may view (pulp's queryset scoping by {@code xhandler.view_domain}: every
     * domain with it on the model, else those with it on the Domain object), paged and filtered as
     * pulpcore's DomainFilter: by name, labels and ordering.
     */
    @Operation(operationId = "listDomains")
    @GET
    @Path("/domains")
    @Transactional
    public PageRepresentation<DomainRepresentation> list(
            @QueryParam("name") String name,
            @QueryParam("name__contains") String nameContains,
            @QueryParam("name__icontains") String nameIcontains,
            @Parameter(description = "Nombres separados por comas.") @QueryParam("name__in") String nameIn,
            @Parameter(description = "Filtro de etiquetas de pulpcore: `clave`, `!clave`, `clave=valor`, `clave!=valor`, `clave~texto`,"
                    + " separados por comas.") @QueryParam("pulp_label_select") String labelSelect,
            @Parameter(description = "`name`, `created_at` o `updated_at`; con `-` delante, descendente.") @QueryParam("ordering") String ordering,
            @QueryParam("limit") Integer limit,
            @QueryParam("offset") Integer offset) {
        int size = PageRepresentation.limit(limit);
        int from = PageRepresentation.offset(offset);
        Comparator<MembershipProvider.VisibleDomain> order = ordering(ordering);
        Rbac.Scope visible = rbac.scope(Permission.VIEW_DOMAIN, null);
        Set<String> names = nameIn == null || nameIn.isBlank() ? null : Set.copyOf(Arrays.stream(nameIn.split(",")).map(String::strip).toList());
        List<MembershipProvider.VisibleDomain> selected = membership.getVisibleDomains(visible.all(), visible.ids()).stream()
                // While domains are disabled only the default one exists
                .filter(r -> domains.resolves(r.name()))
                .filter(r -> name == null || r.name().equals(name))
                .filter(r -> nameContains == null || r.name().contains(nameContains))
                .filter(r -> nameIcontains == null || r.name().toLowerCase(Locale.ROOT).contains(nameIcontains.toLowerCase(Locale.ROOT)))
                .filter(r -> names == null || names.contains(r.name()))
                .filter(r -> Labels.matches(r.labels(), labelSelect))
                .sorted(order)
                .toList();
        List<DomainRepresentation> items = selected.stream()
                .skip(from)
                .limit(size)
                .map(r -> {
                    DomainStorageManager.View view = storage.view(r.id());
                    return new DomainRepresentation(r.id(), ModelToRepresentation.domainPrn(r.id()), ModelToRepresentation.domainHref(r.name()),
                            r.name(), r.description(), r.labels(), ModelToRepresentation.domainStatus(r.status(), view), view.storageClass(),
                            view.settings(), view.redirectToObjectStorage(), r.createdAt(), r.updatedAt());
                })
                .toList();
        return PageRepresentation.of(items, selected.size(), size, from);
    }

    /** A comparator for pulpcore's {@code ordering} (comma-separated fields, {@code -} for descending); name breaks ties. */
    private static Comparator<MembershipProvider.VisibleDomain> ordering(String ordering) {
        List<String> fields = ordering == null || ordering.isBlank() ? List.of("name") : Arrays.stream(ordering.split(",")).map(String::strip).toList();
        Comparator<MembershipProvider.VisibleDomain> result = null;
        for (String field : fields) {
            boolean descending = field.startsWith("-");
            String key = descending ? field.substring(1) : field;
            if (!ORDERINGS.contains(key)) {
                throw ApiException.invalid("invalid_request", "Orden no válido: '" + field + "'. Use name, created_at o updated_at.", null);
            }
            Comparator<MembershipProvider.VisibleDomain> one = switch (key) {
                case "created_at" -> Comparator.comparing(MembershipProvider.VisibleDomain::createdAt, Comparator.nullsLast(Comparator.naturalOrder()));
                case "updated_at" -> Comparator.comparing(MembershipProvider.VisibleDomain::updatedAt, Comparator.nullsLast(Comparator.naturalOrder()));
                default -> Comparator.comparing(MembershipProvider.VisibleDomain::name);
            };
            one = descending ? one.reversed() : one;
            result = result == null ? one : result.thenComparing(one);
        }
        return result.thenComparing(MembershipProvider.VisibleDomain::name);
    }

    /**
     * Creates a domain, as pulpcore: the caller needs {@code xhandler.add_domain} (the locked role
     * {@code xhandler.domain_creator}, assigned globally; platform administrators hold it) and is
     * assigned {@code xhandler.domain_owner} on it.
     */
    @APIResponse(responseCode = "201", description = "Dominio creado.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = DomainRepresentation.class)))
    @APIResponse(responseCode = "403", description = "Sin permiso para crear dominios.",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @APIResponse(responseCode = "409", description = "Ya existe un dominio con ese nombre, o los dominios están desactivados.",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @APIResponse(responseCode = "400", description = "Nombre o etiquetas inválidos.",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "createDomain")
    @POST
    @Path("/domains")
    @Transactional
    public Response create(@Valid CreateDomainRepresentation request) {
        Actor actor = currentActor.get();
        if (actor.userId() == null) {
            throw ApiException.forbidden();
        }
        if (!domains.enabled()) {
            throw ApiException.conflict("domains_disabled",
                    "Los dominios están desactivados en esta instalación: todo vive en el dominio predeterminado.");
        }
        String name = checkName(request.name());
        Map<String, String> labels = Labels.validate(request.labels());
        if (membership.getDomainIdByName(name).isPresent()) {
            throw nameTaken();
        }

        UUID domainId = Ids.newId();
        // pulpcore's storage_class/storage_settings: validated (and the bucket tried) before anything is written
        DomainStorageManager.Spec spec = storage.prepare(domainId, request.storageClass(), request.storageSettings());
        access.setDomain(domainId);

        DomainModel domain = domainProvider.newDomain(domainId);
        representationToModel.updateDomain(request, domain);
        domain.setLabels(labels);
        domain.setRedirectToObjectStorage(request.redirectToObjectStorage() == null || request.redirectToObjectStorage());
        domain.setCreatedBy(actor.subject());
        domainProvider.persist(domain);
        flush();
        storage.applyCurrent(domainId, spec);

        // The creator becomes the domain's owner (the domains policy's creation hook)
        creationHooks.afterCreate("domains", Model.DOMAIN, domainId);
        DomainScope scope = access.enter(domainId);
        auditor.record(scope, "domain.created", "domain", domainId, Map.of("name", name));
        return Response.status(201).entity(modelToRepresentation.toRepresentation(domain, storage.view(domainId))).build();
    }

    @Operation(operationId = "getDomain")
    @GET
    @Path("/domains/{name}")
    @Transactional
    public DomainRepresentation get(@PathParam("name") String name) {
        DomainScope scope = access.enter(name);
        if (!rbac.scope(Permission.VIEW_DOMAIN, null).allows(scope.domainId())) {
            throw ApiException.notFound();
        }
        DomainModel domain = domainProvider.getDomain(scope.domainId()).orElseThrow(ApiException::notFound);
        return modelToRepresentation.toRepresentation(domain, storage.view(scope.domainId()));
    }

    /**
     * The caller's permissions in the domain: global ones, those on the objects inside it and those on
     * the Domain object (pulp's domain policy names {@code my_permissions}; here it is what the UI
     * gates a domain's pages with).
     */
    @Operation(operationId = "getMyDomainPermissions")
    @GET
    @Path("/domains/{name}/my_permissions")
    @Transactional
    public MyPermissionsRepresentation myPermissions(@PathParam("name") String name) {
        DomainScope scope = access.enter(name);
        if (!rbac.scope(Permission.VIEW_DOMAIN, null).allows(scope.domainId())) {
            throw ApiException.notFound();
        }
        return new MyPermissionsRepresentation(List.copyOf(rbac.effectivePermissions(scope.domainId())));
    }

    /**
     * Replaces the domain's name, description and labels, asynchronously as pulpcore's
     * AsyncUpdateMixin: the request validates (format, reserved and taken names, labels, the
     * default domain) and answers the job that applies it. As in pulpcore the name can change:
     * once the job runs the old name stops resolving, so clients follow the new path.
     */
    @APIResponse(responseCode = "200", description = "Nada que cambiar: el dominio, sin tarea (como el AsyncUpdateMixin de pulpcore).",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = DomainRepresentation.class)))
    @APIResponse(responseCode = "202", description = "Actualización encargada a una tarea.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = AsyncOperationResponse.class)))
    @APIResponse(responseCode = "409", description = "Ya existe un dominio con ese nombre, o es el dominio predeterminado.",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @APIResponse(responseCode = "400", description = "Nombre o etiquetas inválidos.",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "updateDomain")
    @PUT
    @Path("/domains/{name}")
    @Transactional
    public Response update(@PathParam("domain") String requestDomain, @PathParam("name") String current,
            @Valid UpdateDomainRepresentation request) {
        Map<String, Object> changes = new LinkedHashMap<>();
        changes.put("name", request.name());
        changes.put("description", RepresentationToModel.description(request.description()));
        changes.put("labels", request.labels() == null ? Map.of() : request.labels());
        // Storage absent stays as it is: a PUT without it must not drop a bucket that holds files
        return requestUpdate(requestDomain, current, changes, request.storageClass(), request.storageSettings(),
                request.redirectToObjectStorage());
    }

    /** Changes some of the domain's name, description and labels, asynchronously (see {@link #update}). */
    @APIResponse(responseCode = "200", description = "Nada que cambiar: el dominio, sin tarea (como el AsyncUpdateMixin de pulpcore).",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = DomainRepresentation.class)))
    @APIResponse(responseCode = "202", description = "Actualización encargada a una tarea.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = AsyncOperationResponse.class)))
    @APIResponse(responseCode = "409", description = "Ya existe un dominio con ese nombre, o es el dominio predeterminado.",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @APIResponse(responseCode = "400", description = "Nombre o etiquetas inválidos.",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "partialUpdateDomain")
    @PATCH
    @Path("/domains/{name}")
    @Transactional
    public Response partialUpdate(@PathParam("domain") String requestDomain, @PathParam("name") String current,
            @Valid PatchDomainRepresentation request) {
        Map<String, Object> changes = new LinkedHashMap<>();
        if (request.name() != null) {
            changes.put("name", request.name());
        }
        if (request.description() != null) {
            changes.put("description", RepresentationToModel.description(request.description()));
        }
        if (request.labels() != null) {
            changes.put("labels", request.labels());
        }
        return requestUpdate(requestDomain, current, changes, request.storageClass(), request.storageSettings(),
                request.redirectToObjectStorage());
    }

    private Response requestUpdate(String requestDomain, String current, Map<String, Object> changes, String storageClass,
            StorageSettingsRepresentation storageSettings, Boolean redirectToObjectStorage) {
        DomainScope scope = access.enter(current);
        UUID domainId = scope.domainId();
        DomainModel domain = domainProvider.getDomainForUpdate(domainId).orElseThrow(ApiException::notFound);
        if (DomainsConfig.DEFAULT.equals(domain.getName())) {
            throw defaultDomain();
        }
        if (storage.isMigrating()) {
            throw migrating();
        }
        if (storageClass != null || storageSettings != null) {
            // As pulp's update: only the settings change; moving the files is POST …/migrate.
            // The keys travel sealed in the job's args (never returned by the jobs API).
            changes.put("storage", storage.prepare(domainId, storageClass == null ? DomainStorageManager.S3 : storageClass, storageSettings).toArgs());
        }
        if (redirectToObjectStorage != null) {
            changes.put("redirect_to_object_storage", redirectToObjectStorage);
        }
        if (changes.containsKey("name")) {
            String name = checkName((String) changes.get("name"));
            if (membership.getDomainIdByName(name).filter(id -> !id.equals(domainId)).isPresent()) {
                throw nameTaken();
            }
        }
        if (changes.containsKey("labels")) {
            @SuppressWarnings("unchecked")
            Map<String, String> labels = (Map<String, String>) changes.get("labels");
            Labels.validate(labels);
        }
        if (unchanged(domain, changes)) {
            // pulpcore's AsyncUpdateMixin: nothing to change answers the object, no task
            return Response.ok(modelToRepresentation.toRepresentation(domain, storage.view(domainId))).build();
        }
        Response accepted = dispatch(requestDomain, scope, DomainUpdateJob.NAME, 2, changes, domainId);
        auditor.record(scope, "domain.update_requested", "domain", domainId, Map.of("fields", List.copyOf(changes.keySet())));
        return accepted;
    }

    /** Whether the requested changes leave the domain as it is (a storage change always counts). */
    private boolean unchanged(DomainModel domain, Map<String, Object> changes) {
        for (Map.Entry<String, Object> change : changes.entrySet()) {
            Object current = switch (change.getKey()) {
                case "name" -> domain.getName();
                case "description" -> domain.getDescription();
                case "labels" -> domain.getLabels() == null ? Map.of() : domain.getLabels();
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
     * pulpcore's dispatch for a domain operation: a task in the request's domain (usually the
     * default one, so a rename never moves it) reserving the target domain exclusively; answers
     * 202 {@code {"task": href}}.
     */
    private Response dispatch(String requestDomain, DomainScope scope, String name, int priority, Map<String, Object> args, UUID target) {
        Map<String, Object> withTarget = new LinkedHashMap<>(args);
        withTarget.put("domain_id", target.toString());
        UUID task = jobStore.dispatchIn(access.idOf(requestDomain), name, priority, withTarget,
                List.of(io.github.projectopenubl.xhandler.utils.Prn.domain(target)), null, scope.actor() == null ? null : scope.actor().userId());
        return Response.accepted(new AsyncOperationResponse(ApiPaths.taskHref(requestDomain, task))).build();
    }

    /** pulpcore's LabelsMixin.set_label: one label set to a value, at once; answers the label. */
    @APIResponse(responseCode = "201", description = "Etiqueta establecida.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = SetLabelRepresentation.class)))
    @Operation(operationId = "setDomainLabel")
    @POST
    @Path("/domains/{name}/set_label")
    @Transactional
    public Response setLabel(@PathParam("name") String name, @Valid SetLabelRepresentation request) {
        DomainScope scope = access.enter(name);
        DomainModel domain = domainProvider.getDomainForUpdate(scope.domainId()).orElseThrow(ApiException::notFound);
        if (DomainsConfig.DEFAULT.equals(domain.getName())) {
            throw defaultDomain();
        }
        Labels.validate(request.key(), request.value());
        Map<String, String> labels = new LinkedHashMap<>(domain.getLabels());
        labels.put(request.key(), request.value());
        domain.setLabels(labels);
        auditor.record(scope, "domain.updated", "domain", scope.domainId(), Map.of("label", request.key()));
        return Response.status(201).entity(request).build();
    }

    /** pulpcore's LabelsMixin.unset_label: removes a label that is set; answers it with the value it had. */
    @APIResponse(responseCode = "201", description = "Etiqueta quitada.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = UnsetLabelRepresentation.class)))
    @APIResponse(responseCode = "400", description = "La etiqueta no está puesta.",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "unsetDomainLabel")
    @POST
    @Path("/domains/{name}/unset_label")
    @Transactional
    public Response unsetLabel(@PathParam("name") String name, @Valid UnsetLabelRepresentation request) {
        DomainScope scope = access.enter(name);
        DomainModel domain = domainProvider.getDomainForUpdate(scope.domainId()).orElseThrow(ApiException::notFound);
        if (DomainsConfig.DEFAULT.equals(domain.getName())) {
            throw defaultDomain();
        }
        if (!domain.getLabels().containsKey(request.key())) {
            throw ApiException.invalid("invalid_request", "La etiqueta '" + request.key() + "' no está puesta en el dominio.", null);
        }
        Map<String, String> labels = new LinkedHashMap<>(domain.getLabels());
        String value = labels.remove(request.key());
        domain.setLabels(labels);
        auditor.record(scope, "domain.updated", "domain", scope.domainId(), Map.of("label", request.key()));
        return Response.status(201).entity(new UnsetLabelRepresentation(request.key(), value)).build();
    }

    /** pulpcore's status inside each domain ({@code /pulp/{domain}/api/v3/status/}); here unknown and foreign domains are 404. */
    @Operation(operationId = "getDomainStatus")
    @GET
    @Path("/status")
    @Transactional
    public StatusRepresentation status(@PathParam("domain") String name) {
        access.enter(name);
        return status.status();
    }

    /**
     * Deletes the domain, as pulpcore does: owners only, only once it has no company (delete them
     * first, as pulpcore refuses while repositories remain), and asynchronously. The domain row
     * is locked while checking, and creating a company share-locks it, so none appears in
     * between. The domain becomes {@code deleting} and a platform job ({@code domains.delete})
     * deletes its files and every row, the domain's own included: its name is free again. A
     * deleting domain grants no permission (its pages are 404s at once); only its members' list
     * still shows it, marked.
     */
    @APIResponse(responseCode = "202", description = "El dominio se está eliminando; lo borra una tarea.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = AsyncOperationResponse.class)))
    @APIResponse(responseCode = "409", description = "El dominio aún tiene empresas, o es el dominio predeterminado.",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "deleteDomain")
    @DELETE
    @Path("/domains/{name}")
    @Transactional
    public Response delete(@PathParam("domain") String requestDomain, @PathParam("name") String name) {
        DomainScope scope = access.enter(name);
        UUID domainId = scope.domainId();
        DomainModel domain = domainProvider.getDomainForUpdate(domainId).orElseThrow(ApiException::notFound);
        checkDeletable(domain);
        if (storage.isMigrating()) {
            throw migrating();
        }
        exits.markForDeletion(domainId);
        auditor.record(scope, "domain.deleted", "domain", domainId, Map.of("name", domain.getName()));
        // The task runs in the request's domain: one of the deleted domain would be among the rows it deletes
        return dispatch(requestDomain.equals(name) ? DomainsConfig.DEFAULT : requestDomain, scope, DomainDeletionJob.NAME, 2, Map.of(), domainId);
    }

    /**
     * Moves the domain's files to another storage, as pulpcore's {@code POST /domains/migrate/}
     * (DomainBackendMigratorSerializer): the request validates the target (and tries the bucket)
     * and records it; a job copies every file, then switches the domain to it. Meanwhile the
     * domain shows {@code migrating}: new files go to the target and reads fall back to the
     * current storage, so nothing is refused. The old files stay (as pulp's).
     */
    @APIResponse(responseCode = "202", description = "Migración encargada a una tarea.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = AsyncOperationResponse.class)))
    @APIResponse(responseCode = "409", description = "Es el dominio predeterminado, o ya se está migrando.",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @APIResponse(responseCode = "400", description = "Almacenamiento inválido o inaccesible.",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "migrateDomainStorage")
    @POST
    @Path("/domains/{name}/migrate")
    @Transactional
    public Response migrate(@PathParam("domain") String requestDomain, @PathParam("name") String name,
            @Valid MigrateDomainStorageRepresentation request) {
        DomainScope scope = access.enter(name);
        UUID domainId = scope.domainId();
        DomainModel domain = domainProvider.getDomainForUpdate(domainId).orElseThrow(ApiException::notFound);
        if (DomainsConfig.DEFAULT.equals(domain.getName())) {
            throw defaultDomain();
        }
        if (storage.isMigrating()) {
            throw migrating();
        }
        DomainStorageManager.Spec spec = storage.prepare(domainId, request.storageClass(), request.storageSettings());
        storage.setTarget(domainId, spec);
        auditor.record(scope, "domain.migrate_requested", "domain", domainId, Map.of("storage_class", spec.storageClass()));
        return dispatch(requestDomain, scope, DomainMigrateJob.NAME, 3, Map.of(), domainId);
    }

    private static ApiException migrating() {
        return ApiException.conflict("domain_migrating", "El dominio está migrando sus archivos a otro almacenamiento. Espere a que termine.");
    }

    private void checkDeletable(DomainModel domain) {
        if (DomainsConfig.DEFAULT.equals(domain.getName())) {
            throw defaultDomain();
        }
        if (!"active".equals(domain.getStatus())) {
            throw ApiException.conflict("not_active", "El dominio no está activo.");
        }
        if (!companyProvider.getCompanies(0, 1).isEmpty()) {
            throw ApiException.conflict("domain_has_companies",
                    "El dominio aún tiene empresas: elimínelas primero.");
        }
        if (exits.hasPendingExport()) {
            throw ApiException.conflict("export_in_progress", "Hay una exportación en curso. Espere a que termine.");
        }
    }

    /** The name, or 422 if it isn't a slug of at most 50 characters or is reserved (pulpcore's rules). */
    static String checkName(String name) {
        if (name == null || !NAME.matcher(name).matches()) {
            throw ApiException.invalid("invalid_request",
                    "El nombre del dominio solo puede tener letras, números, guiones y guiones bajos, hasta 50 caracteres.", null);
        }
        if (RESERVED.contains(name.toLowerCase(Locale.ROOT))) {
            throw ApiException.invalid("invalid_request", "El nombre del dominio no puede ser 'api' ni 'content'.", null);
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

    /** pulpcore's "Default domain can not be updated/deleted." */
    private static ApiException defaultDomain() {
        return ApiException.conflict("default_domain", "El dominio predeterminado no se puede modificar ni eliminar.");
    }

    private static ApiException nameTaken() {
        return ApiException.field("name", "Ya existe un dominio con ese nombre.");
    }
}
