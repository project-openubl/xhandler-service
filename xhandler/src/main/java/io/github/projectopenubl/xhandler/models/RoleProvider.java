package io.github.projectopenubl.xhandler.models;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Storage of {@link RoleModel}s and the permission catalog table (global); every method joins the
 * caller's transaction.
 */
public interface RoleProvider {

    Optional<RoleModel> getRole(UUID id);

    Optional<RoleModel> getRoleByName(String name);

    /** Roles by name fragment (case-insensitive) and lock state, by name. */
    List<RoleModel> getRoles(String name, Boolean locked, io.github.projectopenubl.xhandler.models.jpa.filters.ListQuery query, int offset, int limit);

    long countRoles(String name, Boolean locked, io.github.projectopenubl.xhandler.models.jpa.filters.ListQuery query);

    /** Creates the role; false if the name is taken. */
    boolean addRole(UUID id, String name, String description, boolean locked);

    /** Changes name and description and stamps {@code updated_at}; false if another role has the name. */
    boolean updateRole(UUID id, String name, String description);

    /** Replaces the role's permissions (codenames must be in the catalog table). */
    void setRolePermissions(UUID id, Collection<String> codenames);

    void deleteRole(UUID id);

    /** Locked roles by name, with their ids. */
    Map<String, UUID> getLockedRoles();

    /** Serializes catalog syncs across pods until the transaction ends. */
    void lockCatalog();

    /** A permission of the catalog: its description and the model it is about. */
    record CatalogEntry(String description, String contentType) {}

    /** Upserts every permission of {@code catalog} (by codename) and deletes the others. */
    void syncPermissions(Map<String, CatalogEntry> catalog);
}
