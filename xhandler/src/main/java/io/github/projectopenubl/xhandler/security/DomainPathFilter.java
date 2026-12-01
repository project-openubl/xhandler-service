package io.github.projectopenubl.xhandler.security;

import io.github.projectopenubl.xhandler.resources.ApiPaths;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.UriBuilder;
import java.net.URI;
import org.jboss.resteasy.reactive.server.ServerRequestFilter;

/**
 * pulpcore's DomainMiddleware for this app's URL shape (DESIGN.md §12). With domains disabled the
 * API has no domain segment: {@code {root}api/v1/…} is the default domain's {@code
 * {root}default/api/v1/…}. With domains enabled a path names its domain, and an unknown or
 * unreachable one is a 404 ({@link DomainAccess#idOf}, checked once the route matched).
 */
public class DomainPathFilter {

    private final DomainsConfig domains;
    private final DomainAccess access;

    public DomainPathFilter(DomainsConfig domains, DomainAccess access) {
        this.domains = domains;
        this.access = access;
    }

    @ServerRequestFilter(preMatching = true)
    public void withoutDomain(ContainerRequestContext context) {
        if (domains.enabled()) {
            return;
        }
        URI uri = context.getUriInfo().getRequestUri();
        String path = uri.getRawPath();
        String api = ApiPaths.api();
        // status and the public endpoints have their own routes without a domain
        if (!path.startsWith(api) || path.equals(api + "status") || path.startsWith(api + "public/")) {
            return;
        }
        String rewritten = ApiPaths.root() + DomainsConfig.DEFAULT + "/api/v1/" + path.substring(api.length());
        context.setProperty(REWRITTEN, Boolean.TRUE);
        context.setRequestUri(UriBuilder.fromUri(uri).replacePath(rewritten).build());
    }

    private static final String REWRITTEN = "xhandler.domain-path.rewritten";

    @ServerRequestFilter
    public void knownDomain(ContainerRequestContext context) {
        String domain = context.getUriInfo().getPathParameters().getFirst("domain");
        if (domain != null) {
            // With domains disabled, as pulp's: no path names a domain (only the rewritten ones carry it)
            if (!domains.enabled() && context.getProperty(REWRITTEN) == null) {
                throw io.github.projectopenubl.xhandler.resources.exceptions.ApiException.notFound();
            }
            access.idOf(domain);
        }
    }
}
