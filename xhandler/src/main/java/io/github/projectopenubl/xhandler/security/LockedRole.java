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
    IAM_VIEWER("xhandler.iam_viewer", "Lector de identidades: ve usuarios, grupos y roles.", Scope.GLOBAL, Level.VIEWER);

    private final String roleName;
    private final String description;
    private final Scope scope;
    private final Level level;

    LockedRole(String roleName, String description, Scope scope, Level level) {
        this.roleName = roleName;
        this.description = description;
        this.scope = scope;
        this.level = level;
    }

    public String roleName() {
        return roleName;
    }

    public String description() {
        return description;
    }

    public Set<Permission> permissions() {
        return Permission.of(scope, level);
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
