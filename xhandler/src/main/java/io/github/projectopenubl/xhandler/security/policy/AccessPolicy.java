package io.github.projectopenubl.xhandler.security.policy;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.util.List;
import java.util.Map;

/**
 * pulpcore's {@code core.AccessPolicy} (models/access_policy.py): the statements a viewset's actions
 * are checked against (drf-access-policy: a matching deny wins; otherwise an allow whose conditions
 * all hold; otherwise 403), the creation hooks that give roles on new objects, and whether its
 * lists are scoped to the objects the caller may view.
 */
public record AccessPolicy(List<Statement> statements, List<CreationHook> creationHooks, Map<String, String> querysetScoping) {

    /**
     * One drf-access-policy statement: the actions it covers ({@code "*"} for all), the principals
     * ({@code "*"}, {@code "authenticated"}, {@code "anonymous"}, {@code "admin"} — the superuser —,
     * {@code "group:<name>"}, {@code "id:<user id or username>"}), the effect and the conditions,
     * all of which must hold ({@code "has_model_or_domain_perms:xhandler.add_company"}). Each of
     * action, principal and condition may be one string or a list, as in drf-access-policy.
     */
    public record Statement(
            @JsonFormat(with = JsonFormat.Feature.ACCEPT_SINGLE_VALUE_AS_ARRAY) List<String> action,
            @JsonFormat(with = JsonFormat.Feature.ACCEPT_SINGLE_VALUE_AS_ARRAY) List<String> principal,
            String effect,
            @JsonFormat(with = JsonFormat.Feature.ACCEPT_SINGLE_VALUE_AS_ARRAY) List<String> condition) {

        public Statement {
            action = action == null ? List.of() : action;
            principal = principal == null ? List.of() : principal;
            condition = condition == null ? List.of() : condition;
        }
    }

    /** pulp's creation hooks: {@code add_roles_for_object_creator}, {@code add_roles_for_users}, {@code add_roles_for_groups}. */
    public record CreationHook(String function, Map<String, Object> parameters) {}

    /** The policy of a viewset that declares none (pulp's fallback): only the superuser. */
    public static final AccessPolicy ADMIN_ONLY = new AccessPolicy(
            List.of(new Statement(List.of("*"), List.of("admin"), "allow", List.of())), List.of(), null);
}
