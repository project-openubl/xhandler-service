package io.github.projectopenubl.xhandler.representations.idm;

import jakarta.ws.rs.core.UriBuilder;
import java.util.List;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.jboss.resteasy.reactive.server.core.CurrentRequestManager;

/**
 * A page of a list endpoint, as pulpcore's (DRF's LimitOffsetPagination): {@code ?limit=&offset=},
 * the total {@code count} of what the filters select, and the absolute links to the next and
 * previous pages (null at the ends).
 */
@Schema(description = "Una página de resultados, como las de pulpcore (`?limit=&offset=`): el total de lo que seleccionan los filtros"
        + " y los enlaces a la página siguiente y anterior.")
public record PageRepresentation<T>(
        @Schema(required = true, description = "Cuántos elementos seleccionan los filtros, en todas las páginas.") long count,
        @Schema(nullable = true, description = "La página siguiente (URL absoluta), o null si es la última.") String next,
        @Schema(nullable = true, description = "La página anterior (URL absoluta), o null si es la primera.") String previous,
        @Schema(required = true, description = "Los elementos de la página, como mucho `limit`.") List<T> results) {

    /** pulpcore's PAGE_SIZE. */
    public static final int DEFAULT_LIMIT = 100;

    /** pulpcore has no maximum; this one keeps a single request bounded. */
    public static final int MAX_LIMIT = 1000;

    public static int limit(Integer requested) {
        if (requested == null || requested <= 0) {
            return DEFAULT_LIMIT;
        }
        return Math.min(requested, MAX_LIMIT);
    }

    public static int offset(Integer requested) {
        return requested == null || requested < 0 ? 0 : requested;
    }

    /** The page of {@code results} at {@code offset}, with DRF's next and previous links built from the current request. */
    public static <T> PageRepresentation<T> of(List<T> results, long count, int limit, int offset) {
        String next = null;
        String previous = null;
        var request = CurrentRequestManager.get();
        if (request != null) {
            if (offset + limit < count) {
                next = link(request.getUriInfo().getRequestUriBuilder(), limit, offset + limit);
            }
            if (offset > 0) {
                previous = link(request.getUriInfo().getRequestUriBuilder(), limit, Math.max(offset - limit, 0));
            }
        }
        return new PageRepresentation<>(count, next, previous, results);
    }

    private static String link(UriBuilder uri, int limit, int offset) {
        uri.replaceQueryParam("limit", limit);
        // As DRF: the first page's link carries no offset
        if (offset > 0) {
            uri.replaceQueryParam("offset", offset);
        } else {
            uri.replaceQueryParam("offset");
        }
        return uri.build().toString();
    }
}
