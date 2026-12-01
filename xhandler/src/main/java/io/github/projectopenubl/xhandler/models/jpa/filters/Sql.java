package io.github.projectopenubl.xhandler.models.jpa.filters;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** A piece of a WHERE clause with its named parameters ({@code :pN}), combinable. */
public record Sql(String where, Map<String, Object> params) {

    public static final Sql TRUE = new Sql("TRUE", Map.of());

    /** Binds parameters while building a clause: each value gets a fresh name. */
    public static final class Params {
        private final Map<String, Object> values = new java.util.LinkedHashMap<>();

        public String add(Object value) {
            String name = "p" + values.size();
            values.put(name, value);
            return ":" + name;
        }

        public String addAll(List<?> list) {
            List<String> names = new ArrayList<>();
            list.forEach(v -> names.add(add(v)));
            return String.join(", ", names);
        }

        public Map<String, Object> values() {
            return values;
        }
    }
}
