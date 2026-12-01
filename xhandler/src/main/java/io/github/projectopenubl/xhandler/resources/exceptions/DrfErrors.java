package io.github.projectopenubl.xhandler.resources.exceptions;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Error bodies as pulpcore's (Django REST framework's defaults): a validation error is a 400 with
 * the messages under the field they're about ({@code {"name": ["…"]}}) or under {@code
 * non_field_errors}; every other error is {@code {"detail": "…"}}. Messages are Spanish.
 */
public final class DrfErrors {

    private static final Pattern FIELD = Pattern.compile("[a-z][a-z0-9_]*(\\.[a-z0-9_]+)*");

    private DrfErrors() {}

    /** Whether a detail names a request field ({@code name}, {@code storage_settings.bucket_name}). */
    public static boolean isField(String detail) {
        return detail != null && FIELD.matcher(detail).matches();
    }

    /** A validation error (400): under {@code field} if given, else under {@code non_field_errors}, the detail after the message. */
    public static Map<String, List<String>> validation(String field, String message, String detail) {
        if (field != null) {
            return Map.of(field, List.of(message));
        }
        List<String> messages = new ArrayList<>();
        messages.add(message);
        if (detail != null && !detail.isBlank()) {
            messages.add(detail);
        }
        return Map.of("non_field_errors", List.copyOf(messages));
    }

    /** Any other error: {@code {"detail": …}}, the detail after the message. */
    public static Map<String, String> detail(String message, String detail) {
        return Map.of("detail", detail == null || detail.isBlank() ? message : message + " " + detail);
    }

    /** {@code razonSocial} → {@code razon_social}, as the JSON names fields. */
    public static String snakeCase(String name) {
        return name.replaceAll("([a-z0-9])([A-Z])", "$1_$2").toLowerCase(java.util.Locale.ROOT);
    }

    /** Merges messages per field, keeping the order they came in. */
    public static Map<String, List<String>> byField(List<Map.Entry<String, String>> errors) {
        Map<String, List<String>> merged = new LinkedHashMap<>();
        for (Map.Entry<String, String> error : errors) {
            merged.computeIfAbsent(error.getKey(), k -> new ArrayList<>()).add(error.getValue());
        }
        return merged;
    }
}
