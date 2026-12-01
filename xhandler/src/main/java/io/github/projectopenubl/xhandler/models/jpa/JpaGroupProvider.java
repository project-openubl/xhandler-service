package io.github.projectopenubl.xhandler.models.jpa;

import io.github.projectopenubl.xhandler.models.jpa.filters.Filters;
import io.github.projectopenubl.xhandler.models.jpa.filters.ListQuery;
import io.github.projectopenubl.xhandler.models.jpa.filters.Sql;
import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import io.github.projectopenubl.xhandler.models.GroupModel;
import io.github.projectopenubl.xhandler.models.GroupProvider;
import io.github.projectopenubl.xhandler.models.UserModel;
import io.github.projectopenubl.xhandler.utils.Times;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@ApplicationScoped
@Transactional(Transactional.TxType.MANDATORY)
public class JpaGroupProvider implements GroupProvider {

    private final EntityManager em;

    public JpaGroupProvider(EntityManager em) {
        this.em = em;
    }

    @Override
    public Optional<GroupModel> getGroup(UUID id) {
        return all(em.createNativeQuery("SELECT id, name, created_at FROM xhandler.app_group WHERE id = :id")
                .setParameter("id", id).getResultList()).stream().findFirst();
    }

    @Override
    public GroupCounts getGroupCounts(UUID id) {
        Object[] r = (Object[]) em.createNativeQuery("""
                        SELECT (SELECT count(*) FROM xhandler.group_user WHERE group_id = :id),
                               (SELECT count(*) FROM xhandler.group_role WHERE group_id = :id)""")
                .setParameter("id", id).getSingleResult();
        return new GroupCounts(((Number) r[0]).longValue(), ((Number) r[1]).longValue());
    }

    @Override
    public Optional<GroupModel> getGroupByName(String name) {
        return all(em.createNativeQuery("SELECT id, name, created_at FROM xhandler.app_group WHERE name = :n")
                .setParameter("n", name).getResultList()).stream().findFirst();
    }

    @Override
    public List<GroupModel> getGroups(String name, ListQuery query, int offset, int limit) {
        Sql.Params params = new Sql.Params();
        String extra = query.where(params, (k, v) -> groupTerm(k, v, params));
        var q = em.createNativeQuery("SELECT id, name, created_at FROM xhandler.app_group"
                        + " WHERE (CAST(:n AS text) IS NULL OR name ILIKE '%' || CAST(:n AS text) || '%') AND (" + extra + ")"
                        + " ORDER BY " + query.orderBy(GROUP_ORDERING, "name", "id") + " LIMIT :limit OFFSET :offset")
                .setParameter("n", JpaUserProvider.blankToNull(name)).setParameter("limit", limit).setParameter("offset", offset);
        params.values().forEach(q::setParameter);
        return all(q.getResultList());
    }

    private static final java.util.Map<String, String> GROUP_ORDERING = java.util.Map.of("name", "name", "xh_created", "created_at", "pk", "id");

    /** pulp's GroupFilter (name lookups) and the base filters, as SQL. */
    private static String groupTerm(String key, String value, Sql.Params params) {
        if (key.equals("name") || key.startsWith("name__")) {
            String sql = Filters.text("name", key.substring("name".length()), value, params, "name");
            if (sql != null) {
                return sql;
            }
        }
        return switch (key) {
            case "xh_id__in" -> Filters.inIds("id", Filters.uuids(value, key), params);
            case "prn__in" -> Filters.inIds("id", Filters.prns(value, "xhandler.group", key), params);
            case "xh_href__in" -> Filters.inIds("id", Filters.hrefs(value, "xhandler.group", key), params);
            default -> throw ApiException.field("q", "El filtro '" + key + "' no existe.");
        };
    }

    @Override
    public long countGroups(String name, ListQuery query) {
        Sql.Params params = new Sql.Params();
        String extra = query.where(params, (k, v) -> groupTerm(k, v, params));
        var q = em.createNativeQuery("SELECT count(*) FROM xhandler.app_group"
                        + " WHERE (CAST(:n AS text) IS NULL OR name ILIKE '%' || CAST(:n AS text) || '%') AND (" + extra + ")")
                .setParameter("n", JpaUserProvider.blankToNull(name));
        params.values().forEach(q::setParameter);
        return ((Number) q.getSingleResult()).longValue();
    }

    @Override
    public boolean addGroup(UUID id, String name) {
        return em.createNativeStatement("INSERT INTO xhandler.app_group (id, name) VALUES (:id, :n) ON CONFLICT (name) DO NOTHING")
                .setParameter("id", id).setParameter("n", name).execute() == 1;
    }

    @Override
    public boolean renameGroup(UUID id, String name) {
        return em.createNativeStatement("""
                        UPDATE xhandler.app_group SET name = :n WHERE id = :id
                        AND NOT EXISTS (SELECT 1 FROM xhandler.app_group WHERE name = :n AND id <> :id)""")
                .setParameter("id", id).setParameter("n", name).execute() == 1;
    }

    @Override
    public void deleteGroup(UUID id) {
        em.createNativeStatement("DELETE FROM xhandler.app_group WHERE id = :id").setParameter("id", id).execute();
    }

    @Override
    public List<UserModel> getGroupUsers(UUID groupId, ListQuery query, int offset, int limit) {
        Sql.Params params = new Sql.Params();
        String extra = query.where(params, (k, v) -> JpaUserProvider.userTerm(k, v, params));
        var q = em.createNativeQuery("SELECT " + JpaUserProvider.COLUMNS
                        + " FROM xhandler.app_user u JOIN xhandler.group_user gu ON gu.user_id = u.id WHERE gu.group_id = :g AND (" + extra + ")"
                        + " ORDER BY " + query.orderBy(JpaUserProvider.USER_ORDERING, "username", "u.id") + " LIMIT :limit OFFSET :offset")
                .setParameter("g", groupId).setParameter("limit", limit).setParameter("offset", offset);
        params.values().forEach(q::setParameter);
        return JpaUserProvider.all(q.getResultList());
    }

    @Override
    public long countGroupUsers(UUID groupId, ListQuery query) {
        Sql.Params params = new Sql.Params();
        String extra = query.where(params, (k, v) -> JpaUserProvider.userTerm(k, v, params));
        var q = em.createNativeQuery("SELECT count(*) FROM xhandler.app_user u JOIN xhandler.group_user gu ON gu.user_id = u.id"
                + " WHERE gu.group_id = :g AND (" + extra + ")").setParameter("g", groupId);
        params.values().forEach(q::setParameter);
        return ((Number) q.getSingleResult()).longValue();
    }

    @Override
    public boolean addGroupUser(UUID groupId, UUID userId) {
        return em.createNativeStatement("INSERT INTO xhandler.group_user (group_id, user_id) VALUES (:g, :u) ON CONFLICT DO NOTHING")
                .setParameter("g", groupId).setParameter("u", userId).execute() == 1;
    }

    @Override
    public boolean removeGroupUser(UUID groupId, UUID userId) {
        return em.createNativeStatement("DELETE FROM xhandler.group_user WHERE group_id = :g AND user_id = :u")
                .setParameter("g", groupId).setParameter("u", userId).execute() == 1;
    }

    @SuppressWarnings("unchecked")
    private static List<GroupModel> all(List<?> rows) {
        return ((List<Object[]>) rows).stream().map(r -> new GroupModel((UUID) r[0], (String) r[1], Times.toInstant(r[2]))).toList();
    }
}
