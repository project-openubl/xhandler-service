package io.github.projectopenubl.xhandler.resources;

import io.github.projectopenubl.xhandler.representations.idm.PageRepresentation;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerResponseContext;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;
import org.jboss.resteasy.reactive.server.ServerResponseFilter;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * pulpcore's {@code fields} and {@code exclude_fields} query parameters (drf_queryfields on every
 * serializer): only the named top-level fields of each object, or all but those. On a page they
 * apply to each result.
 */
public class QueryFields {

    private final ObjectMapper json;

    public QueryFields(ObjectMapper json) {
        this.json = json;
    }

    @ServerResponseFilter
    public void select(ContainerRequestContext request, ContainerResponseContext response) {
        String fields = request.getUriInfo().getQueryParameters().getFirst("fields");
        String exclude = request.getUriInfo().getQueryParameters().getFirst("exclude_fields");
        Object entity = response.getEntity();
        if ((fields == null && exclude == null) || entity == null || response.getStatus() / 100 != 2
                || entity instanceof byte[] || entity instanceof String || entity instanceof java.io.InputStream) {
            return;
        }
        Set<String> keep = names(fields);
        Set<String> drop = names(exclude);
        JsonNode tree = json.valueToTree(entity);
        if (entity instanceof PageRepresentation<?> && tree.get("results") != null) {
            tree.get("results").forEach(item -> prune(item, keep, drop));
        } else if (tree.isArray()) {
            tree.forEach(item -> prune(item, keep, drop));
        } else {
            prune(tree, keep, drop);
        }
        response.setEntity(tree);
    }

    private static void prune(JsonNode node, Set<String> keep, Set<String> drop) {
        if (!(node instanceof ObjectNode object)) {
            return;
        }
        if (keep != null) {
            object.retain(keep);
        }
        if (drop != null) {
            object.remove(drop);
        }
    }

    private static Set<String> names(String value) {
        return value == null ? null : Arrays.stream(value.split(",")).map(String::strip).filter(s -> !s.isEmpty()).collect(Collectors.toSet());
    }
}
