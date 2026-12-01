package io.github.projectopenubl.xhandler.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.MultivaluedHashMap;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.core.UriInfo;
import java.lang.reflect.Proxy;
import java.net.URI;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * pulpcore's {@code DOMAIN_ENABLED=False} routing, end to end through the filter: {@code {root}api/v1/…}
 * becomes the default domain's path, and a path naming a domain is a 404. A plain unit test with
 * stubbed request contexts: a Quarkus test profile would restart Dev Services (Keycloak) under the
 * rest of the suite and break user sync.
 */
class DomainPathFilterTest {

    /** A request: its URI (rewritable), properties and the matched path parameters. */
    static final class Request {
        URI uri;
        final Map<String, Object> properties = new HashMap<>();
        final MultivaluedMap<String, String> pathParams = new MultivaluedHashMap<>();

        Request(String uri) {
            this.uri = URI.create("http://localhost" + uri);
        }

        ContainerRequestContext context() {
            UriInfo info = (UriInfo) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {UriInfo.class}, (p, m, a) -> switch (m.getName()) {
                case "getRequestUri" -> uri;
                case "getPathParameters" -> pathParams;
                default -> throw new UnsupportedOperationException(m.getName());
            });
            return (ContainerRequestContext) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {ContainerRequestContext.class},
                    (p, m, a) -> switch (m.getName()) {
                        case "getUriInfo" -> info;
                        case "setRequestUri" -> {
                            uri = (URI) a[a.length - 1];
                            yield null;
                        }
                        case "setProperty" -> properties.put((String) a[0], a[1]);
                        case "getProperty" -> properties.get((String) a[0]);
                        default -> throw new UnsupportedOperationException(m.getName());
                    });
        }
    }

    private static DomainPathFilter filter(boolean enabled) {
        return new DomainPathFilter(() -> enabled, null);
    }

    @Test
    void with_domains_disabled_paths_without_a_domain_are_the_default_domains() {
        Request request = new Request("/xhandler/api/v1/companies/?limit=1");
        filter(false).withoutDomain(request.context());
        assertEquals("/xhandler/default/api/v1/companies/", request.uri.getPath());
        assertEquals("limit=1", request.uri.getQuery());
    }

    @Test
    void status_and_public_endpoints_keep_their_paths() {
        for (String path : new String[] {"/xhandler/api/v1/status", "/xhandler/api/v1/public/documents/abc"}) {
            Request request = new Request(path);
            filter(false).withoutDomain(request.context());
            assertEquals(path, request.uri.getPath());
        }
    }

    @Test
    void with_domains_disabled_a_path_naming_a_domain_is_a_404() {
        Request request = new Request("/xhandler/default/api/v1/companies/");
        request.pathParams.putSingle("domain", "default");
        ApiException e = assertThrows(ApiException.class, () -> filter(false).knownDomain(request.context()));
        assertEquals(404, e.status());
    }

    @Test
    void with_domains_enabled_nothing_is_rewritten() {
        Request request = new Request("/xhandler/api/v1/companies/");
        filter(true).withoutDomain(request.context());
        assertEquals("/xhandler/api/v1/companies/", request.uri.getPath());
        assertNull(request.properties.get("xhandler.domain-path.rewritten"));
    }
}
