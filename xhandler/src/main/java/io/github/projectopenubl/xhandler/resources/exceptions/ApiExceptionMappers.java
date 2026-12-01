package io.github.projectopenubl.xhandler.resources.exceptions;

import jakarta.ws.rs.core.MediaType;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import jakarta.validation.ConstraintViolationException;
import jakarta.ws.rs.core.Response;
import org.jboss.resteasy.reactive.server.ServerExceptionMapper;

/** Maps exceptions to pulpcore's (DRF's) error bodies ({@link DrfErrors}). */
public class ApiExceptionMappers {

    @ServerExceptionMapper
    public Response api(ApiException e) {
        // DRF has no 422: a validation error is a 400
        int status = e.status() == 422 ? 400 : e.status();
        Object body = status == 400 && ApiException.LIST.equals(e.field())
                ? List.of(e.getMessage())
                : status == 400
                ? DrfErrors.validation(e.field(), e.getMessage(), e.field() == null ? e.detail() : null)
                : DrfErrors.detail(e.getMessage(), e.detail());
        return Response.status(status).type(MediaType.APPLICATION_JSON_TYPE).entity(body).build();
    }

    @ServerExceptionMapper
    public Response validation(ConstraintViolationException e) {
        List<Map.Entry<String, String>> errors = e.getConstraintViolations().stream()
                .sorted(Comparator.comparing(v -> v.getPropertyPath().toString()))
                .map(v -> Map.entry(field(v.getPropertyPath()), v.getMessage()))
                .toList();
        return Response.status(400).type(MediaType.APPLICATION_JSON_TYPE).entity(DrfErrors.byField(errors)).build();
    }

    /** The request field of a violation: the last node of {@code method.argument.field}, snake_case. */
    private static String field(jakarta.validation.Path path) {
        String field = null;
        for (jakarta.validation.Path.Node node : path) {
            if (node.getKind() == jakarta.validation.ElementKind.PROPERTY) {
                field = node.getName();
            }
        }
        return field == null ? "non_field_errors" : DrfErrors.snakeCase(field);
    }
}
