package io.github.projectopenubl.xhandler.security.policy;

import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import io.github.projectopenubl.xhandler.security.Permission;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What pulpcore accepts in an AccessPolicy update, checked before it reaches the table: statements
 * in drf-access-policy's grammar with pulpcore's global conditions, the creation hooks pulpcore
 * knows and queryset scoping by {@code scope_queryset}. A policy that saved must also evaluate.
 */
public final class AccessPolicyValidation {

    static final Set<String> CONDITIONS = Set.of("has_model_perms", "has_domain_perms", "has_obj_perms", "has_model_or_domain_perms",
            "has_model_or_obj_perms", "has_model_or_domain_or_obj_perms");
    static final Set<String> HOOKS = Set.of("add_roles_for_object_creator", "add_roles_for_users", "add_roles_for_groups");
    private static final Set<String> STATEMENT_KEYS = Set.of("action", "principal", "effect", "condition");

    private AccessPolicyValidation() {}

    public static void statements(List<Map<String, Object>> statements) {
        if (statements == null) {
            throw ApiException.field("statements", "Este campo es obligatorio.");
        }
        for (Map<String, Object> statement : statements) {
            for (String key : statement.keySet()) {
                if (!STATEMENT_KEYS.contains(key)) {
                    throw ApiException.field("statements", "Clave no soportada en una sentencia: '" + key + "'.");
                }
            }
            if (strings(statement.get("action"), "action").isEmpty()) {
                throw ApiException.field("statements", "Cada sentencia necesita 'action'.");
            }
            for (String principal : strings(statement.get("principal"), "principal")) {
                if (!(Set.of("*", "authenticated", "anonymous", "admin").contains(principal) || principal.startsWith("group:")
                        || principal.startsWith("id:"))) {
                    throw ApiException.field("statements", "Principal desconocido: '" + principal + "'.");
                }
            }
            if (strings(statement.get("principal"), "principal").isEmpty()) {
                throw ApiException.field("statements", "Cada sentencia necesita 'principal'.");
            }
            Object effect = statement.get("effect");
            if (!"allow".equals(effect) && !"deny".equals(effect)) {
                throw ApiException.field("statements", "'effect' es 'allow' o 'deny'.");
            }
            for (String condition : strings(statement.get("condition"), "condition")) {
                int colon = condition.indexOf(':');
                String name = colon < 0 ? condition : condition.substring(0, colon);
                if (!CONDITIONS.contains(name) || colon < 0) {
                    throw ApiException.field("statements", "Condición desconocida: '" + condition + "'.");
                }
                if (Permission.byCodename(condition.substring(colon + 1)).isEmpty()) {
                    throw ApiException.field("statements", "Permiso desconocido en la condición: '" + condition + "'.");
                }
            }
        }
    }

    public static void creationHooks(List<Map<String, Object>> hooks) {
        if (hooks == null) {
            return;
        }
        for (Map<String, Object> hook : hooks) {
            if (!HOOKS.contains(hook.get("function"))) {
                throw ApiException.field("creation_hooks", "Función desconocida: '" + hook.get("function") + "'.");
            }
            if (!(hook.get("parameters") instanceof Map<?, ?> parameters) || !(parameters.get("roles") instanceof List<?>)) {
                throw ApiException.field("creation_hooks", "Cada función necesita 'parameters' con 'roles'.");
            }
        }
    }

    public static void querysetScoping(Map<String, Object> scoping) {
        if (scoping != null && !scoping.isEmpty() && !"scope_queryset".equals(scoping.get("function"))) {
            throw ApiException.field("queryset_scoping", "La única función es 'scope_queryset'.");
        }
    }

    private static List<String> strings(Object value, String key) {
        if (value == null) {
            return List.of();
        }
        if (value instanceof String s) {
            return List.of(s);
        }
        if (value instanceof List<?> list && list.stream().allMatch(String.class::isInstance)) {
            return list.stream().map(String.class::cast).toList();
        }
        throw ApiException.field("statements", "'" + key + "' es un texto o una lista de textos.");
    }
}
