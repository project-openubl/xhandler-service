package io.github.projectopenubl.xhandler.resources;

import io.github.projectopenubl.xhandler.representations.idm.PageRepresentation;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ResourceInfo;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.jboss.resteasy.reactive.server.ServerRequestFilter;

/**
 * pulpcore's filter conventions on every list endpoint (one answering a {@link
 * PageRepresentation}), as its BaseFilterSet: a query parameter the endpoint doesn't declare is a
 * 400 {@code {"errors": ["Invalid Filter: 'x'"]}} instead of being ignored.
 */
public class ListFilters {

    // pulp's filters.py: always allowed, whether the list declares them or not
    private static final Set<String> ALWAYS = Set.of("fields", "exclude_fields", "limit", "offset", "minimal", "page_size", "ordering", "format");

    private final Map<Method, Set<String>> declared = new ConcurrentHashMap<>();

    @ServerRequestFilter
    public void knownFilters(ContainerRequestContext context, ResourceInfo resource) {
        Method method = resource.getResourceMethod();
        if (method == null || !PageRepresentation.class.equals(method.getReturnType())) {
            return;
        }
        Set<String> allowed = declared.computeIfAbsent(method, ListFilters::queryParams);
        // pulp's BaseFilterSet always allows these (drf_queryfields and pagination)
        List<String> unknown = context.getUriInfo().getQueryParameters().keySet().stream()
                .filter(p -> !allowed.contains(p) && !ALWAYS.contains(p)).sorted().toList();
        if (!unknown.isEmpty()) {
            throw new WebApplicationException(Response.status(400).type(MediaType.APPLICATION_JSON_TYPE)
                    .entity(Map.of("errors", unknown.stream().map(p -> "Invalid Filter: '" + p + "'").toList())).build());
        }
    }

    private static Set<String> queryParams(Method method) {
        Set<String> names = new HashSet<>();
        for (Annotation[] annotations : method.getParameterAnnotations()) {
            for (Annotation annotation : annotations) {
                if (annotation instanceof QueryParam query) {
                    names.add(query.value());
                }
            }
        }
        return Set.copyOf(names);
    }
}
