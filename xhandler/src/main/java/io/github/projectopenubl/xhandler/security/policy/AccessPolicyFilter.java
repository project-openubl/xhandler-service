package io.github.projectopenubl.xhandler.security.policy;

import io.github.projectopenubl.xhandler.resources.NubefactResource;
import io.github.projectopenubl.xhandler.resources.PublicDocumentResource;
import io.github.projectopenubl.xhandler.resources.PublicLookupResource;
import io.github.projectopenubl.xhandler.resources.StatusResource;
import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import io.github.projectopenubl.xhandler.security.CurrentActor;
import io.github.projectopenubl.xhandler.security.DomainAccess;
import io.github.projectopenubl.xhandler.security.Permission;
import io.github.projectopenubl.xhandler.security.Permission.Model;
import io.github.projectopenubl.xhandler.security.Rbac;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ResourceInfo;
import jakarta.ws.rs.core.MultivaluedMap;
import java.util.Set;
import java.util.UUID;
import org.jboss.resteasy.reactive.server.ServerRequestFilter;

/**
 * pulpcore's {@code AccessPolicyFromDB} permission class (access_policy.py): before a resource method
 * runs, its viewset's policy is evaluated for the action (the method's name) with the request's
 * domain and, for object conditions, the object named by the viewset's path parameter. No allowing
 * statement is a 403 (DRF's "You do not have permission to perform this action.").
 *
 * <p>The public endpoints have no policy; a viewset that declares none is superuser-only
 * (pulpcore's fallback), like the platform's SUNAT endpoints, PSE and maintenance resources.
 */
public class AccessPolicyFilter {

    private static final Set<Class<?>> PUBLIC = Set.of(StatusResource.class, PublicDocumentResource.class,
            PublicLookupResource.class, NubefactResource.class);

    private final AccessPolicyStore store;
    private final Rbac rbac;
    private final CurrentActor currentActor;
    private final DomainAccess access;
    private final PolicyPrincipals principals;

    public AccessPolicyFilter(AccessPolicyStore store, Rbac rbac, CurrentActor currentActor, DomainAccess access,
            PolicyPrincipals principals) {
        this.principals = principals;
        this.store = store;
        this.rbac = rbac;
        this.currentActor = currentActor;
        this.access = access;
    }

    @ServerRequestFilter(priority = 6000)
    public void check(ContainerRequestContext context, ResourceInfo info) {
        Class<?> resource = info.getResourceClass();
        if (resource == null || PUBLIC.contains(resource)) {
            return;
        }
        DefaultAccessPolicies.Binding binding = DefaultAccessPolicies.binding(resource);
        AccessPolicy policy = binding == null ? AccessPolicy.ADMIN_ONLY : store.policy(binding.viewset());
        MultivaluedMap<String, String> params = context.getUriInfo().getPathParameters();
        Request request = new Request(binding, params);
        if (!allowed(policy, info.getResourceMethod().getName(), request)) {
            throw ApiException.forbidden();
        }
    }

    /** What the conditions are evaluated against: the request's domain and the action's object. */
    private final class Request {
        private final DefaultAccessPolicies.Binding binding;
        private final MultivaluedMap<String, String> params;
        private UUID domainId;
        private Object objectId;
        private boolean resolved;

        Request(DefaultAccessPolicies.Binding binding, MultivaluedMap<String, String> params) {
            this.binding = binding;
            this.params = params;
        }

        UUID domainId() {
            resolve();
            return domainId;
        }

        Object objectId() {
            resolve();
            return objectId;
        }

        Model model() {
            return binding == null ? null : binding.model();
        }

        private void resolve() {
            if (resolved) {
                return;
            }
            resolved = true;
            String domain = params.getFirst("domain");
            domainId = domain == null ? null : access.idOf(domain);
            if (binding == null || binding.objectParam() == null) {
                return;
            }
            String value = params.getFirst(binding.objectParam());
            if (value == null) {
                // A domain action on the list route (migrate) acts on the request's domain
                objectId = binding.model() == Model.DOMAIN ? domainId : null;
                return;
            }
            if (binding.model() == Model.DOMAIN) {
                // The domains resource names its object by pk; others name the request's domain by name
                if ("domain".equals(binding.objectParam())) {
                    objectId = access.idOf(value);
                } else {
                    try {
                        objectId = java.util.UUID.fromString(value);
                    } catch (IllegalArgumentException e) {
                        throw io.github.projectopenubl.xhandler.resources.exceptions.ApiException.notFound();
                    }
                }
            } else {
                objectId = value;
            }
        }
    }

    private boolean allowed(AccessPolicy policy, String action, Request request) {
        boolean allow = false;
        for (AccessPolicy.Statement statement : policy.statements()) {
            if (!(statement.action().contains("*") || statement.action().contains(action))
                    || statement.principal().stream().noneMatch(this::principal)) {
                continue;
            }
            if (!statement.condition().stream().allMatch(c -> condition(c, request))) {
                continue;
            }
            if ("deny".equals(statement.effect())) {
                return false;
            }
            allow = true;
        }
        return allow;
    }

    /** drf-access-policy's principals. */
    private boolean principal(String principal) {
        return switch (principal) {
            case "*" -> true;
            case "authenticated" -> currentActor.isAuthenticated();
            case "anonymous" -> !currentActor.isAuthenticated();
            case "admin" -> currentActor.isAuthenticated() && rbac.isSuperuser();
            default -> {
                if (!currentActor.isAuthenticated()) {
                    yield false;
                }
                if (principal.startsWith("group:")) {
                    yield principals.inGroup(principal.substring("group:".length()));
                }
                if (principal.startsWith("id:")) {
                    yield principals.is(principal.substring("id:".length()));
                }
                yield false;
            }
        };
    }

    /** pulpcore's global access conditions ({@code name:permission}). */
    private boolean condition(String condition, Request request) {
        int colon = condition.indexOf(':');
        String name = colon < 0 ? condition : condition.substring(0, colon);
        Permission permission = colon < 0 ? null : Permission.of(condition.substring(colon + 1));
        return switch (name) {
            case "has_model_perms" -> rbac.hasModelPerm(permission);
            case "has_domain_perms" -> rbac.hasDomainPerm(permission, request.domainId());
            case "has_obj_perms" -> rbac.hasObjPerm(permission, request.model(), request.objectId());
            case "has_model_or_domain_perms" -> rbac.hasModelOrDomainPerm(permission, request.domainId());
            case "has_model_or_obj_perms" -> rbac.hasModelOrObjPerm(permission, request.model(), request.objectId());
            case "has_model_or_domain_or_obj_perms" ->
                    rbac.hasModelOrDomainOrObjPerm(permission, request.domainId(), request.model(), request.objectId());
            default -> throw new IllegalStateException("unknown access condition " + condition);
        };
    }
}
