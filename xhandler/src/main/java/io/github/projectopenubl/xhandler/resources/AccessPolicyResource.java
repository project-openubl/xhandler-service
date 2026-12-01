package io.github.projectopenubl.xhandler.resources;

import io.github.projectopenubl.xhandler.managers.IamAudit;
import io.github.projectopenubl.xhandler.models.AccessPolicyProvider;
import io.github.projectopenubl.xhandler.models.AccessPolicyProvider.PolicyDetail;
import io.github.projectopenubl.xhandler.models.jpa.filters.ListQuery;
import io.github.projectopenubl.xhandler.representations.idm.AccessPolicyRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.AccessPolicyUpdateRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.PageRepresentation;
import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import io.github.projectopenubl.xhandler.security.DomainsConfig;
import io.github.projectopenubl.xhandler.security.policy.AccessPolicy;
import io.github.projectopenubl.xhandler.security.policy.AccessPolicyStore;
import io.github.projectopenubl.xhandler.security.policy.AccessPolicyValidation;
import io.github.projectopenubl.xhandler.security.policy.DefaultAccessPolicies;
import io.github.projectopenubl.xhandler.utils.Prn;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.QueryParam;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import tools.jackson.core.type.TypeReference;

/**
 * pulpcore's AccessPolicyViewSet (viewsets/access_policy.py): list, retrieve and update the access
 * policies (an update marks the policy customized, so the startup sync leaves it alone), and
 * {@code reset} back to its default. No default policy, so superuser-only, as in pulpcore.
 */
@Path("/{domain}/api/v1/access_policies")
public class AccessPolicyResource {

    private static final TypeReference<List<Map<String, Object>>> LIST = new TypeReference<>() {};
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {};

    private final AccessPolicyProvider policies;
    private final AccessPolicyStore store;
    private final IamAudit iamAudit;

    public AccessPolicyResource(AccessPolicyProvider policies, AccessPolicyStore store, IamAudit iamAudit) {
        this.policies = policies;
        this.store = store;
        this.iamAudit = iamAudit;
    }

    @Operation(operationId = "listAccessPolicies", summary = "Las políticas de acceso (solo superusuario)")
    @GET
    @Transactional
    public PageRepresentation<AccessPolicyRepresentation> list(
            @QueryParam("viewset_name") String name, @QueryParam("viewset_name__iexact") String iexact,
            @QueryParam("viewset_name__in") String in, @QueryParam("viewset_name__contains") String contains,
            @QueryParam("viewset_name__icontains") String icontains, @QueryParam("viewset_name__startswith") String startswith,
            @QueryParam("viewset_name__istartswith") String istartswith, @QueryParam("viewset_name__regex") String regex,
            @QueryParam("viewset_name__iregex") String iregex, @QueryParam("customized") Boolean customized,
            @QueryParam("xh_id__in") String ids, @QueryParam("prn__in") String prns, @QueryParam("xh_href__in") String hrefs,
            @QueryParam("q") String q, @QueryParam("ordering") String ordering,
            @QueryParam("limit") Integer limit, @QueryParam("offset") Integer offset) {
        ListQuery query = BaseFilters.with(BaseFilters.own("viewset_name", name, "viewset_name__iexact", iexact, "viewset_name__in", in,
                "viewset_name__contains", contains, "viewset_name__icontains", icontains, "viewset_name__startswith", startswith,
                "viewset_name__istartswith", istartswith, "viewset_name__regex", regex, "viewset_name__iregex", iregex,
                "customized", customized), ids, prns, hrefs, q, ordering);
        int size = PageRepresentation.limit(limit);
        int from = PageRepresentation.offset(offset);
        return PageRepresentation.of(policies.getPolicies(query, from, size).stream().map(AccessPolicyResource::view).toList(),
                policies.countPolicies(query), size, from);
    }

    @Operation(operationId = "getAccessPolicy", summary = "Una política de acceso (solo superusuario)")
    @GET
    @Path("/{policyId}")
    @Transactional
    public AccessPolicyRepresentation get(@PathParam("policyId") UUID policyId) {
        return view(policy(policyId));
    }

    @APIResponse(responseCode = "200", description = "La política, personalizada.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = AccessPolicyRepresentation.class)))
    @APIResponse(responseCode = "400", description = "Sentencias, funciones de creación o alcance no válidos.",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "updateAccessPolicy", summary = "Reemplaza una política de acceso (solo superusuario)")
    @PUT
    @Path("/{policyId}")
    @Transactional
    public AccessPolicyRepresentation update(@PathParam("policyId") UUID policyId, AccessPolicyUpdateRepresentation request) {
        PolicyDetail current = policy(policyId);
        AccessPolicyUpdateRepresentation body = request == null ? new AccessPolicyUpdateRepresentation(null, null, null) : request;
        return save(current, body.statements(), body.creationHooks() == null ? List.of() : body.creationHooks(), body.querysetScoping());
    }

    @APIResponse(responseCode = "200", description = "La política, personalizada.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = AccessPolicyRepresentation.class)))
    @APIResponse(responseCode = "400", description = "Sentencias, funciones de creación o alcance no válidos.",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "ApiError")))
    @Operation(operationId = "partialUpdateAccessPolicy", summary = "Cambia partes de una política de acceso (solo superusuario)")
    @PATCH
    @Path("/{policyId}")
    @Transactional
    public AccessPolicyRepresentation partialUpdate(@PathParam("policyId") UUID policyId, AccessPolicyUpdateRepresentation request) {
        PolicyDetail current = policy(policyId);
        AccessPolicyUpdateRepresentation body = request == null ? new AccessPolicyUpdateRepresentation(null, null, null) : request;
        return save(current,
                body.statements() != null ? body.statements() : AccessPolicyStore.fromJson(current.statements(), LIST),
                body.creationHooks() != null ? body.creationHooks() : AccessPolicyStore.fromJson(current.creationHooks(), LIST),
                body.querysetScoping() != null ? body.querysetScoping()
                        : current.querysetScoping() == null ? null : AccessPolicyStore.fromJson(current.querysetScoping(), MAP));
    }

    /** pulpcore's {@code reset}: back to the viewset's default, no longer customized. */
    @Operation(operationId = "resetAccessPolicy", summary = "Devuelve una política a su valor por defecto (solo superusuario)")
    @POST
    @Path("/{policyId}/reset")
    @Transactional
    public AccessPolicyRepresentation reset(@PathParam("policyId") UUID policyId) {
        PolicyDetail current = policy(policyId);
        AccessPolicy defaults = DefaultAccessPolicies.policies().get(current.viewsetName());
        if (defaults == null) {
            throw ApiException.nonField("El viewset de esta política ya no existe.");
        }
        policies.updatePolicy(policyId, AccessPolicyStore.toJson(defaults.statements()), AccessPolicyStore.toJson(defaults.creationHooks()),
                AccessPolicyStore.toJson(defaults.querysetScoping()), false);
        store.invalidate();
        iamAudit.record("access_policy.reset", "accesspolicy", policyId, Map.of("viewset", current.viewsetName()));
        return view(policy(policyId));
    }

    private AccessPolicyRepresentation save(PolicyDetail current, List<Map<String, Object>> statements, List<Map<String, Object>> hooks,
            Map<String, Object> scoping) {
        AccessPolicyValidation.statements(statements);
        AccessPolicyValidation.creationHooks(hooks);
        AccessPolicyValidation.querysetScoping(scoping);
        Map<String, Object> effectiveScoping = scoping == null || scoping.isEmpty() ? null : scoping;
        policies.updatePolicy(current.id(), AccessPolicyStore.toJson(statements), AccessPolicyStore.toJson(hooks),
                AccessPolicyStore.toJson(effectiveScoping), true);
        store.invalidate();
        iamAudit.record("access_policy.updated", "accesspolicy", current.id(), Map.of("viewset", current.viewsetName()));
        return view(policy(current.id()));
    }

    private PolicyDetail policy(UUID id) {
        return policies.getPolicy(id).orElseThrow(ApiException::notFound);
    }

    static AccessPolicyRepresentation view(PolicyDetail p) {
        return new AccessPolicyRepresentation(ApiPaths.domainApi(DomainsConfig.DEFAULT) + "access_policies/" + p.id() + "/",
                Prn.of("accesspolicy", p.id()), p.created(), p.updated(), p.viewsetName(),
                AccessPolicyStore.fromJson(p.statements(), LIST),
                p.creationHooks() == null ? List.of() : AccessPolicyStore.fromJson(p.creationHooks(), LIST),
                p.querysetScoping() == null ? null : AccessPolicyStore.fromJson(p.querysetScoping(), MAP),
                p.customized());
    }
}
