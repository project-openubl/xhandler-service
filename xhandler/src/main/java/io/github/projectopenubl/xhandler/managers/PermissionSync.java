package io.github.projectopenubl.xhandler.managers;

import io.github.projectopenubl.xhandler.models.RoleModel;
import io.github.projectopenubl.xhandler.models.RoleProvider;
import io.github.projectopenubl.xhandler.security.LockedRole;
import io.github.projectopenubl.xhandler.security.Permission;
import io.github.projectopenubl.xhandler.utils.Ids;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.jboss.logging.Logger;

/**
 * Mirrors {@link Permission} into the {@code permission} table and keeps the locked roles in step at
 * startup, as pulpcore's {@code adjust_roles} does after migrating (DESIGN.md §6). Pods starting
 * together take turns on an advisory lock; every write is an idempotent upsert.
 */
@ApplicationScoped
public class PermissionSync {

    private static final Logger LOG = Logger.getLogger(PermissionSync.class);

    private final RoleProvider roles;

    public PermissionSync(RoleProvider roles) {
        this.roles = roles;
    }

    void onStart(@Observes StartupEvent event) {
        QuarkusTransaction.requiringNew().run(this::sync);
    }

    void sync() {
        roles.lockCatalog();
        Map<String, RoleProvider.CatalogEntry> catalog = new LinkedHashMap<>();
        for (Permission permission : Permission.values()) {
            catalog.put(permission.codename(), new RoleProvider.CatalogEntry(permission.description(), permission.model().label()));
        }
        roles.syncPermissions(catalog);

        Map<String, UUID> existing = new LinkedHashMap<>(roles.getLockedRoles());
        for (LockedRole locked : LockedRole.values()) {
            UUID id = existing.remove(locked.roleName());
            if (id == null && !roles.addRole(Ids.newId(), locked.roleName(), locked.description(), true)) {
                // Custom roles can't use the xhandler. prefix, so the name is a locked role created by another pod
                LOG.debugf("locked role %s already exists", locked.roleName());
            }
            RoleModel role = roles.getRoleByName(locked.roleName()).orElseThrow();
            if (!Objects.equals(role.description(), locked.description())) {
                roles.updateRole(role.id(), role.name(), locked.description());
            }
            Set<String> wanted = locked.codenames();
            if (!wanted.equals(new TreeSet<>(role.permissions()))) {
                roles.setRolePermissions(role.id(), wanted);
                LOG.infof("locked role %s now has %d permissions", locked.roleName(), wanted.size());
            }
        }
        // Locked roles no longer in the catalog go, with their assignments
        existing.forEach((name, id) -> {
            roles.deleteRole(id);
            LOG.infof("deleted obsolete locked role %s", name);
        });
    }
}
