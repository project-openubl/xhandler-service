package io.github.projectopenubl.xhandler.models.jpa;

import io.github.projectopenubl.xhandler.models.jpa.filters.Filters;
import io.github.projectopenubl.xhandler.models.jpa.filters.ListQuery;
import io.github.projectopenubl.xhandler.models.jpa.filters.Sql;
import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import io.github.projectopenubl.xhandler.models.GroupModel;
import io.github.projectopenubl.xhandler.models.UserModel;
import io.github.projectopenubl.xhandler.models.UserProvider;
import io.github.projectopenubl.xhandler.utils.Times;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@ApplicationScoped
@Transactional(Transactional.TxType.MANDATORY)
public class JpaUserProvider implements UserProvider {

    static final String COLUMNS = "u.id, u.kind, u.subject, u.username, u.email, u.first_name, u.last_name, u.is_active, u.date_joined, u.last_login";

    private final EntityManager em;

    public JpaUserProvider(EntityManager em) {
        this.em = em;
    }

    @Override
    public Optional<UserModel> getUserBySubject(String kind, String subject) {
        return one(em.createNativeQuery("SELECT " + COLUMNS + " FROM xhandler.app_user u WHERE u.kind = :k AND u.subject = :s")
                .setParameter("k", kind).setParameter("s", subject).getResultList());
    }

    @Override
    public UserModel upsertUser(UUID newId, UserClaims claims) {
        em.createNativeStatement("""
                        UPDATE xhandler.app_user SET username = username || '~' || left(CAST(id AS text), 8), is_active = false,
                            email = NULL
                        WHERE username = :u AND NOT (kind = :k AND subject = :s)""")
                .setParameter("u", claims.username()).setParameter("k", claims.kind()).setParameter("s", claims.subject())
                .execute();
        return one(em.createNativeQuery("""
                        INSERT INTO xhandler.app_user AS u (id, kind, subject, username, email, first_name, last_name, last_login)
                        VALUES (:id, :k, :s, :u, :email, :first, :last, now())
                        ON CONFLICT (kind, subject) DO UPDATE SET username = EXCLUDED.username, email = EXCLUDED.email,
                            first_name = EXCLUDED.first_name, last_name = EXCLUDED.last_name, last_login = now()
                        RETURNING\s""" + COLUMNS)
                .setParameter("id", newId).setParameter("k", claims.kind()).setParameter("s", claims.subject())
                .setParameter("u", claims.username()).setParameter("email", claims.email())
                .setParameter("first", claims.firstName()).setParameter("last", claims.lastName())
                .getResultList()).orElseThrow();
    }

    @Override
    public Optional<UserModel> getUser(UUID id) {
        return one(em.createNativeQuery("SELECT " + COLUMNS + " FROM xhandler.app_user u WHERE u.id = :id")
                .setParameter("id", id).getResultList());
    }

    @Override
    public long countUserRoles(UUID id) {
        return ((Number) em.createNativeQuery("SELECT count(*) FROM xhandler.user_role WHERE user_id = :id")
                .setParameter("id", id).getSingleResult()).longValue();
    }

    @Override
    public Optional<UserModel> getUserByUsername(String username) {
        return one(em.createNativeQuery("SELECT " + COLUMNS + " FROM xhandler.app_user u WHERE u.username = :u")
                .setParameter("u", username).getResultList());
    }

    @Override
    public List<UserModel> getUsers(String username, String email, Boolean active, ListQuery query, int offset, int limit) {
        Sql.Params params = new Sql.Params();
        String extra = query.where(params, (k, v) -> userTerm(k, v, params));
        var q = em.createNativeQuery("SELECT " + COLUMNS + " FROM xhandler.app_user u"
                        + " WHERE (CAST(:u AS text) IS NULL OR u.username ILIKE '%' || CAST(:u AS text) || '%')"
                        + " AND (CAST(:e AS text) IS NULL OR lower(u.email) = lower(CAST(:e AS text)))"
                        + " AND (CAST(:a AS boolean) IS NULL OR u.is_active = CAST(:a AS boolean))"
                        + " AND (" + extra + ") ORDER BY " + query.orderBy(USER_ORDERING, "username", "u.id") + " LIMIT :limit OFFSET :offset")
                .setParameter("u", blankToNull(username)).setParameter("e", blankToNull(email)).setParameter("a", active)
                .setParameter("limit", limit).setParameter("offset", offset);
        params.values().forEach(q::setParameter);
        return all(q.getResultList());
    }

    /** pulp's UserViewSet ordering fields. */
    private static final java.util.Map<String, String> USER_ORDERING = java.util.Map.of("username", "u.username", "email", "u.email",
            "first_name", "u.first_name", "last_name", "u.last_name", "is_active", "u.is_active", "date_joined", "u.date_joined", "pk", "u.id");

    /** pulp's UserFilter (username, email, names, is_active) and the base filters, as SQL. */
    private static String userTerm(String key, String value, Sql.Params params) {
        for (String field : java.util.List.of("username", "email", "first_name", "last_name")) {
            if (key.equals(field) || key.startsWith(field + "__")) {
                String sql = Filters.text("u." + field, key.substring(field.length()), value, params, field);
                if (sql != null) {
                    return sql;
                }
            }
        }
        return switch (key) {
            case "is_active" -> "u.is_active = " + params.add(Boolean.parseBoolean(value));
            case "xh_id__in" -> Filters.inIds("u.id", Filters.uuids(value, key), params);
            case "prn__in" -> Filters.inIds("u.id", Filters.prns(value, "xhandler.user", key), params);
            case "xh_href__in" -> Filters.inIds("u.id", Filters.hrefs(value, "xhandler.user", key), params);
            default -> throw ApiException.field("q", "El filtro '" + key + "' no existe.");
        };
    }

    @Override
    public long countUsers(String username, String email, Boolean active, ListQuery query) {
        Sql.Params params = new Sql.Params();
        String extra = query.where(params, (k, v) -> userTerm(k, v, params));
        var q = em.createNativeQuery("SELECT count(*) FROM xhandler.app_user u"
                        + " WHERE (CAST(:u AS text) IS NULL OR u.username ILIKE '%' || CAST(:u AS text) || '%')"
                        + " AND (CAST(:e AS text) IS NULL OR lower(u.email) = lower(CAST(:e AS text)))"
                        + " AND (CAST(:a AS boolean) IS NULL OR u.is_active = CAST(:a AS boolean)) AND (" + extra + ")")
                .setParameter("u", blankToNull(username)).setParameter("e", blankToNull(email)).setParameter("a", active);
        params.values().forEach(q::setParameter);
        return ((Number) q.getSingleResult()).longValue();
    }

    @Override
    public void setActive(UUID id, boolean active) {
        em.createNativeStatement("UPDATE xhandler.app_user SET is_active = :a WHERE id = :id")
                .setParameter("a", active).setParameter("id", id).execute();
    }

    @Override
    public List<UserModel> getUsersExact(String q) {
        return all(em.createNativeQuery("SELECT " + COLUMNS + " FROM xhandler.app_user u"
                        + " WHERE u.is_active AND (u.username = :q OR lower(u.email) = lower(:q)) ORDER BY u.username LIMIT 20")
                .setParameter("q", q).getResultList());
    }

    @Override
    public Map<UUID, List<GroupModel>> getGroupsOfUsers(Collection<UUID> userIds) {
        Map<UUID, List<GroupModel>> groups = new LinkedHashMap<>();
        if (userIds.isEmpty()) {
            return groups;
        }
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("""
                        SELECT gu.user_id, g.id, g.name, g.created_at FROM xhandler.group_user gu
                        JOIN xhandler.app_group g ON g.id = gu.group_id
                        WHERE gu.user_id IN (:ids) ORDER BY g.name""")
                .setParameter("ids", userIds).getResultList();
        for (Object[] r : rows) {
            groups.computeIfAbsent((UUID) r[0], k -> new ArrayList<>()).add(new GroupModel((UUID) r[1], (String) r[2], Times.toInstant(r[3])));
        }
        return groups;
    }

    static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    static UserModel row(Object[] r) {
        return new UserModel((UUID) r[0], (String) r[1], (String) r[2], (String) r[3], (String) r[4], (String) r[5], (String) r[6],
                Boolean.TRUE.equals(r[7]), Times.toInstant(r[8]), Times.toInstant(r[9]));
    }

    @SuppressWarnings("unchecked")
    private static Optional<UserModel> one(List<?> rows) {
        return ((List<Object[]>) rows).stream().findFirst().map(JpaUserProvider::row);
    }

    @SuppressWarnings("unchecked")
    static List<UserModel> all(List<?> rows) {
        return ((List<Object[]>) rows).stream().map(JpaUserProvider::row).toList();
    }
}
