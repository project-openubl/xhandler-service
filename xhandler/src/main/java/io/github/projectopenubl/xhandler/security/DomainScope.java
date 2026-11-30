package io.github.projectopenubl.xhandler.security;

import java.util.Arrays;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * The domain a request works in, who is acting and the actor's permission codenames there
 * (DESIGN.md §6).
 */
public record DomainScope(UUID domainId, Actor actor, Set<String> permissions) {

    private static final Set<String> ALL = Arrays.stream(Permission.values()).map(Permission::codename).collect(Collectors.toUnmodifiableSet());

    public DomainScope {
        permissions = Set.copyOf(permissions);
    }

    /** Platform work in a domain (workers, schedules, the admin API): every permission. */
    public static DomainScope platform(UUID domainId, Actor actor) {
        return new DomainScope(domainId, actor, ALL);
    }

    public boolean has(Permission permission) {
        return permissions.contains(permission.codename());
    }
}
