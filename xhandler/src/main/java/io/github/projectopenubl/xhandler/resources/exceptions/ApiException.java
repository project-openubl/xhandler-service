package io.github.projectopenubl.xhandler.resources.exceptions;

/**
 * An error for API clients: HTTP status, a Spanish message, an optional detail, and for a
 * validation error the request field it's about. Answered in pulpcore's (DRF's) shape by {@link
 * ApiExceptionMappers}; the {@code kind} names the case for the code and the logs, never the wire.
 */
public class ApiException extends RuntimeException {

    private final int status;
    private final String kind;
    private final String detail;
    private final String field;

    public ApiException(int status, String kind, String message, String detail) {
        this(status, kind, message, detail, status == 400 || status == 422 ? (DrfErrors.isField(detail) ? detail : null) : null);
    }

    private ApiException(int status, String kind, String message, String detail, String field) {
        super(message);
        this.status = status;
        this.kind = kind;
        this.detail = detail;
        this.field = field;
    }

    public ApiException(int status, String kind, String message) {
        this(status, kind, message, null);
    }

    public static ApiException notFound() {
        return new ApiException(404, "not_found", "No encontrado.");
    }

    public static ApiException forbidden() {
        return new ApiException(403, "forbidden", "No tiene permiso para realizar esta acción.");
    }

    public static ApiException conflict(String kind, String message) {
        return new ApiException(409, kind, message);
    }

    /** A validation error (400); a {@code detail} that names a request field puts the message under it. */
    public static ApiException invalid(String kind, String message, String detail) {
        return new ApiException(400, kind, message, detail);
    }

    /** A validation error about one request field (400 {@code {field: [message]}}), as DRF's field validators. */
    public static ApiException field(String field, String message) {
        return new ApiException(400, "invalid_" + field, message, null, field);
    }

    /** A validation error raised with a plain message, as DRF's {@code ValidationError("…")}: a 400 whose body is {@code ["message"]}. */
    public static ApiException list(String message) {
        return new ApiException(400, "invalid", message, null, LIST);
    }

    /** The marker {@link #field()} carries for a list-bodied validation error. */
    public static final String LIST = "__list__";

    /** A validation error about the request as a whole (400 {@code {non_field_errors: [message]}}). */
    public static ApiException nonField(String message) {
        return new ApiException(400, "invalid_request", message, null, null);
    }

    public int status() {
        return status;
    }

    public String kind() {
        return kind;
    }

    public String detail() {
        return detail;
    }

    /** The request field a validation error is about, or null. */
    public String field() {
        return field;
    }
}
