package io.github.projectopenubl.xhandler.models.jpa;

import io.github.projectopenubl.xhandler.models.jpa.filters.Filters;
import io.github.projectopenubl.xhandler.models.jpa.filters.ListQuery;
import io.github.projectopenubl.xhandler.models.jpa.filters.Sql;
import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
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
    public List<RoleModel> getRoles(String name, Boolean locked, ListQuery query, int offset, int limit) {
        Sql.Params params = new Sql.Params();
        String extra = query.where(params, (k, v) -> roleTerm(k, v, params));
        var q = em.createNativeQuery(SELECT
                        + "WHERE (CAST(:n AS text) IS NULL OR r.name ILIKE '%' || CAST(:n AS text) || '%')"
                        + " AND (CAST(:l AS boolean) IS NULL OR r.locked = CAST(:l AS boolean)) AND (" + extra + ")"
                        + " ORDER BY " + query.orderBy(ROLE_ORDERING, "name", "r.id") + " LIMIT :limit OFFSET :offset")
                .setParameter("n", JpaUserProvider.blankToNull(name)).setParameter("l", locked)
                .setParameter("limit", limit).setParameter("offset", offset);
        params.values().forEach(q::setParameter);
        return all(q.getResultList());
    }

    /** pulp's RoleViewSet ordering fields. */
    private static final java.util.Map<String, String> ROLE_ORDERING = java.util.Map.of("name", "r.name", "description", "r.description",
            "locked", "r.locked", "xh_created", "r.created_at", "xh_last_updated", "r.updated_at", "pk", "r.id");

    /** Endpoint segments to content types, for {@code for_object_type} given as an href. */
    private static final java.util.Map<String, String> SEGMENTS = java.util.Map.ofEntries(
            java.util.Map.entry("domains", "domain"), java.util.Map.entry("companies", "company"), java.util.Map.entry("tasks", "task"),
            java.util.Map.entry("groups", "group"), java.util.Map.entry("users", "user"), java.util.Map.entry("roles", "role"),
            java.util.Map.entry("documents", "document"), java.util.Map.entry("drafts", "draft"), java.util.Map.entry("reports", "report"),
            java.util.Map.entry("receptions", "reception"), java.util.Map.entry("webhooks", "webhook"),
            java.util.Map.entry("sending-holds", "sendinghold"), java.util.Map.entry("notifications", "notification"));

    /** The content type an href (of a list or an object), a PRN or a type names. */
    static String objectType(String value) {
        if (value.startsWith("prn:")) {
            String[] parts = value.split(":");
            return parts.length == 3 && parts[1].startsWith("xhandler.") ? parts[1].substring("xhandler.".length()) : value;
        }
        if (value.contains("/")) {
            // Trailing slashes trimmed by hand: no backtracking regex over user input
            int end = value.length();
            while (end > 0 && value.charAt(end - 1) == '/') {
                end--;
            }
            String[] segments = value.substring(0, end).split("/");
            for (int i = segments.length - 1; i >= 0; i--) {
                if (SEGMENTS.containsKey(segments[i])) {
                    return SEGMENTS.get(segments[i]);
                }
            }
            throw ApiException.field("for_object_type", "No se reconoce el tipo de objeto de '" + value + "'.");
        }
        return value;
    }

    /** pulp's RoleFilter (name and description lookups, locked) and the base filters, as SQL. */
    private static String roleTerm(String key, String value, Sql.Params params) {
        for (String field : java.util.List.of("name", "description")) {
            if (key.equals(field) || key.startsWith(field + "__")) {
                String sql = Filters.text("r." + field, key.substring(field.length()), value, params, field);
                if (sql != null) {
                    return sql;
                }
            }
        }
        return switch (key) {
            case "locked" -> "r.locked = " + params.add(Boolean.parseBoolean(value));
            // pulp's contains_permission: roles holding any of these codenames
            case "contains_permission" -> "EXISTS (SELECT 1 FROM xhandler.role_permission rp WHERE rp.role_id = r.id AND rp.codename IN ("
                    + params.addAll(Filters.csv(value)) + "))";
            // pulp's for_object_type: roles all of whose permissions are on that object type
            case "for_object_type" -> {
                String type = objectType(value);
                String t = params.add(type);
                yield "EXISTS (SELECT 1 FROM xhandler.role_permission rp JOIN xhandler.permission p ON p.codename = rp.codename"
                        + " WHERE rp.role_id = r.id AND p.content_type = " + t + ")"
                        + " AND NOT EXISTS (SELECT 1 FROM xhandler.role_permission rp JOIN xhandler.permission p ON p.codename = rp.codename"
                        + " WHERE rp.role_id = r.id AND p.content_type IS DISTINCT FROM " + t + ")";
            }
            case "xh_id__in" -> Filters.inIds("r.id", Filters.uuids(value, key), params);
            case "prn__in" -> Filters.inIds("r.id", Filters.prns(value, "xhandler.role", key), params);
            case "xh_href__in" -> Filters.inIds("r.id", Filters.hrefs(value, "xhandler.role", key), params);
            default -> throw ApiException.field("q", "El filtro '" + key + "' no existe.");
        };
    }

    @Override
    public long countRoles(String name, Boolean locked, ListQuery query) {
        Sql.Params params = new Sql.Params();
        String extra = query.where(params, (k, v) -> roleTerm(k, v, params));
        var q = em.createNativeQuery("SELECT count(*) FROM xhandler.role r"
                        + " WHERE (CAST(:n AS text) IS NULL OR r.name ILIKE '%' || CAST(:n AS text) || '%')"
                        + " AND (CAST(:l AS boolean) IS NULL OR r.locked = CAST(:l AS boolean)) AND (" + extra + ")")
                .setParameter("n", JpaUserProvider.blankToNull(name)).setParameter("l", locked);
        params.values().forEach(q::setParameter);
        return ((Number) q.getSingleResult()).longValue();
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
