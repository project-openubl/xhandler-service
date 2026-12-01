package io.github.projectopenubl.xhandler.models.jpa;

import io.github.projectopenubl.xhandler.models.RoleModel;
import io.github.projectopenubl.xhandler.models.RoleProvider;
import io.github.projectopenubl.xhandler.utils.Times;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@ApplicationScoped
@Transactional(Transactional.TxType.MANDATORY)
public class JpaRoleProvider implements RoleProvider {

    private static final String SELECT = """
            SELECT r.id, r.name, r.description, r.locked, r.created_at, r.updated_at,
                   (SELECT string_agg(rp.codename, ',' ORDER BY rp.codename) FROM xhandler.role_permission rp WHERE rp.role_id = r.id)
            FROM xhandler.role r
            """;

    private final EntityManager em;

    public JpaRoleProvider(EntityManager em) {
        this.em = em;
    }

    @Override
    public Optional<RoleModel> getRole(UUID id) {
        return all(em.createNativeQuery(SELECT + "WHERE r.id = :id").setParameter("id", id).getResultList()).stream().findFirst();
    }

    @Override
    public Optional<RoleModel> getRoleByName(String name) {
        return all(em.createNativeQuery(SELECT + "WHERE r.name = :n").setParameter("n", name).getResultList()).stream().findFirst();
    }

    @Override
    public List<RoleModel> getRoles(String name, Boolean locked, int offset, int limit) {
        return all(em.createNativeQuery(SELECT
                        + "WHERE (CAST(:n AS text) IS NULL OR r.name ILIKE '%' || CAST(:n AS text) || '%')"
                        + " AND (CAST(:l AS boolean) IS NULL OR r.locked = CAST(:l AS boolean))"
                        + " ORDER BY r.name LIMIT :limit OFFSET :offset")
                .setParameter("n", JpaUserProvider.blankToNull(name)).setParameter("l", locked)
                .setParameter("limit", limit).setParameter("offset", offset).getResultList());
    }

    @Override
    public long countRoles(String name, Boolean locked) {
        return ((Number) em.createNativeQuery("SELECT count(*) FROM xhandler.role r"
                        + " WHERE (CAST(:n AS text) IS NULL OR r.name ILIKE '%' || CAST(:n AS text) || '%')"
                        + " AND (CAST(:l AS boolean) IS NULL OR r.locked = CAST(:l AS boolean))")
                .setParameter("n", JpaUserProvider.blankToNull(name)).setParameter("l", locked).getSingleResult()).longValue();
    }

    @Override
    public boolean addRole(UUID id, String name, String description, boolean locked) {
        return em.createNativeStatement("""
                        INSERT INTO xhandler.role (id, name, description, locked) VALUES (:id, :n, :d, :l)
                        ON CONFLICT (name) DO NOTHING""")
                .setParameter("id", id).setParameter("n", name).setParameter("d", description).setParameter("l", locked)
                .execute() == 1;
    }

    @Override
    public boolean updateRole(UUID id, String name, String description) {
        return em.createNativeStatement("""
                        UPDATE xhandler.role SET name = :n, description = :d, updated_at = now() WHERE id = :id
                        AND NOT EXISTS (SELECT 1 FROM xhandler.role WHERE name = :n AND id <> :id)""")
                .setParameter("id", id).setParameter("n", name).setParameter("d", description).execute() == 1;
    }

    @Override
    public void setRolePermissions(UUID id, Collection<String> codenames) {
        em.createNativeStatement("DELETE FROM xhandler.role_permission WHERE role_id = :id").setParameter("id", id).execute();
        for (String codename : codenames) {
            em.createNativeStatement("INSERT INTO xhandler.role_permission (role_id, codename) VALUES (:id, :c)")
                    .setParameter("id", id).setParameter("c", codename).execute();
        }
        em.createNativeStatement("UPDATE xhandler.role SET updated_at = now() WHERE id = :id").setParameter("id", id).execute();
    }

    @Override
    public void deleteRole(UUID id) {
        em.createNativeStatement("DELETE FROM xhandler.role WHERE id = :id").setParameter("id", id).execute();
    }

    @Override
    public Map<String, UUID> getLockedRoles() {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("SELECT name, id FROM xhandler.role WHERE locked ORDER BY name").getResultList();
        Map<String, UUID> roles = new LinkedHashMap<>();
        rows.forEach(r -> roles.put((String) r[0], (UUID) r[1]));
        return roles;
    }

    @Override
    public void lockCatalog() {
        em.createNativeQuery("SELECT count(*) FROM (SELECT pg_advisory_xact_lock(hashtext('xhandler.permission_catalog'))) l")
                .getSingleResult();
    }

    @Override
    public void syncPermissions(Map<String, CatalogEntry> catalog) {
        for (Map.Entry<String, CatalogEntry> permission : catalog.entrySet()) {
            em.createNativeStatement("""
                            INSERT INTO xhandler.permission (codename, description, content_type) VALUES (:c, :d, :t)
                            ON CONFLICT (codename) DO UPDATE SET description = EXCLUDED.description, content_type = EXCLUDED.content_type
                            WHERE (xhandler.permission.description, xhandler.permission.content_type)
                                  IS DISTINCT FROM (EXCLUDED.description, EXCLUDED.content_type)""")
                    .setParameter("c", permission.getKey()).setParameter("d", permission.getValue().description())
                    .setParameter("t", permission.getValue().contentType()).execute();
        }
        em.createNativeStatement("DELETE FROM xhandler.permission WHERE codename NOT IN (:codenames)")
                .setParameter("codenames", catalog.keySet()).execute();
    }

    @SuppressWarnings("unchecked")
    private static List<RoleModel> all(List<?> rows) {
        return ((List<Object[]>) rows).stream()
                .map(r -> new RoleModel((UUID) r[0], (String) r[1], (String) r[2], Boolean.TRUE.equals(r[3]), Times.toInstant(r[4]),
                        Times.toInstant(r[5]), JpaMembershipProvider.split((String) r[6])))
                .toList();
    }
}
