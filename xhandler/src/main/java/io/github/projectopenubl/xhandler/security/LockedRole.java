package io.github.projectopenubl.xhandler.security;

import io.github.projectopenubl.xhandler.security.Permission.Level;
import io.github.projectopenubl.xhandler.security.Permission.Scope;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * The built-in roles (pulpcore's locked roles), derived from {@link Permission}: {@link
 * PermissionSync} creates them at startup and nobody can change them through the API.
 */
public enum LockedRole {
    DOMAIN_OWNER("xhandler.domain_owner", "Propietario del dominio: todos los permisos del dominio.", Scope.DOMAIN, Level.OWNER),
    DOMAIN_ADMIN("xhandler.domain_admin", "Administrador del dominio: todo menos la salida del dominio.", Scope.DOMAIN, Level.ADMIN),
    DOMAIN_OPERATOR("xhandler.domain_operator", "Operador del dominio: emite y opera comprobantes, borradores y reportes.",
            Scope.DOMAIN, Level.OPERATOR),
    DOMAIN_VIEWER("xhandler.domain_viewer", "Lector del dominio: solo lectura.", Scope.DOMAIN, Level.VIEWER),
    IAM_ADMIN("xhandler.iam_admin", "Administrador de identidades: usuarios, grupos, roles y asignaciones.", Scope.GLOBAL, Level.OWNER),
    IAM_VIEWER("xhandler.iam_viewer", "Lector de identidades: ve usuarios, grupos y roles.", Scope.GLOBAL, Level.VIEWER),
    /** pulpcore's core.domain_creator: only the permission to create domains, assigned globally. */
    DOMAIN_CREATOR("xhandler.domain_creator", "Creador de dominios: crea dominios y es su propietario.", Set.of(Permission.ADD_DOMAIN));

    /** Permissions held only through their own role, never through the level-derived ones (as in pulpcore). */
    private static final Set<Permission> OWN_ROLE = Set.of(Permission.ADD_DOMAIN);

    private final String roleName;
    private final String description;
    private final Scope scope;
    private final Level level;
    private final Set<Permission> explicit;

    LockedRole(String roleName, String description, Scope scope, Level level) {
        this.roleName = roleName;
        this.description = description;
        this.scope = scope;
        this.level = level;
        this.explicit = null;
    }

    LockedRole(String roleName, String description, Set<Permission> permissions) {
        this.roleName = roleName;
        this.description = description;
        this.scope = Scope.GLOBAL;
        this.level = null;
        this.explicit = permissions;
    }

    public String roleName() {
        return roleName;
    }

    public String description() {
        return description;
    }

    public Set<Permission> permissions() {
        if (explicit != null) {
            return explicit;
        }
        Set<Permission> derived = new java.util.HashSet<>(Permission.of(scope, level));
        derived.removeAll(OWN_ROLE);
        return derived;
    }

    public Set<String> codenames() {
        return permissions().stream().map(Permission::codename).collect(Collectors.toCollection(TreeSet::new));
    }

    public static Optional<LockedRole> byName(String name) {
        for (LockedRole role : values()) {
            if (role.roleName.equals(name)) {
                return Optional.of(role);
            }
        }
        return Optional.empty();
    }
}
