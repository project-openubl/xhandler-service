package io.github.projectopenubl.xhandler.security.policy;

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
     * One statement: the actions it covers ({@code "*"} for all), the principal ({@code
     * "authenticated"}, {@code "admin"} — the superuser — or {@code "*"}), the effect and the conditions,
     * all of which must hold ({@code "has_model_or_domain_perms:xhandler.add_company"}).
     */
    public record Statement(List<String> action, String principal, String effect, List<String> condition) {}

    /** pulp's creation hooks: {@code add_roles_for_object_creator}, {@code add_roles_for_users}, {@code add_roles_for_groups}. */
    public record CreationHook(String function, Map<String, Object> parameters) {}

    /** The policy of a viewset that declares none (pulp's fallback): only the superuser. */
    public static final AccessPolicy ADMIN_ONLY = new AccessPolicy(
            List.of(new Statement(List.of("*"), "admin", "allow", List.of())), List.of(), null);
}
