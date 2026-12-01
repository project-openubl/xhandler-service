package io.github.projectopenubl.xhandler.resources;

import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import io.github.projectopenubl.xhandler.resources.exceptions.DrfErrors;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * pulpcore's ValidateFieldsMixin: a body field the serializer doesn't declare is a 400
 * {@code {"field": ["Unexpected field"]}}. Checked per endpoint (the app's JSON reader ignores
 * unknown fields, which engine replies and task arguments rely on).
 */
public final class KnownFields {

    private KnownFields() {}

    /** Refuses the keys of {@code body} that aren't components of {@code representation} (snake_case). */
    public static void check(Map<String, ?> body, Class<? extends Record> representation) {
        if (body == null) {
            return;
        }
        Set<String> known = Arrays.stream(representation.getRecordComponents()).map(c -> DrfErrors.snakeCase(c.getName()))
                .collect(Collectors.toSet());
        for (String key : body.keySet()) {
            if (!known.contains(key)) {
                throw ApiException.field(key, "Campo inesperado.");
            }
        }
    }
}
