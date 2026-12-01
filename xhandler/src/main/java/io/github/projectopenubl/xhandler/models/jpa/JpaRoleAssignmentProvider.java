package io.github.projectopenubl.xhandler.models.jpa;

import io.github.projectopenubl.xhandler.models.RoleAssignmentModel;
import io.github.projectopenubl.xhandler.models.RoleAssignmentProvider;
import io.github.projectopenubl.xhandler.utils.Times;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@ApplicationScoped
@Transactional(Transactional.TxType.MANDATORY)
public class JpaRoleAssignmentProvider implements RoleAssignmentProvider {

    private final EntityManager em;

    public JpaRoleAssignmentProvider(EntityManager em) {
        this.em = em;
    }

    // The domain is named through a SECURITY DEFINER function: domains are behind row-level security
    private static String select(Principal p) {
        return "SELECT a.id, a." + p.column + ", r.id, r.name, r.description, a.domain_id,"
                + " CASE WHEN a.domain_id IS NULL THEN NULL ELSE xhandler.domain_name(a.domain_id) END, a.created_at"
                + " FROM xhandler." + p.table + " a JOIN xhandler.role r ON r.id = a.role_id ";
    }

    @Override
    public List<RoleAssignmentModel> getAssignments(Principal p, UUID principalId, String role, String domainName, int offset, int limit) {
        return all(em.createNativeQuery(select(p) + "WHERE a." + p.column + " = :p"
                        + " AND (CAST(:r AS text) IS NULL OR r.name ILIKE '%' || CAST(:r AS text) || '%')"
                        + " AND (CAST(:d AS text) IS NULL"
                        + "      OR (CAST(:d AS text) = '' AND a.domain_id IS NULL)"
                        + "      OR (a.domain_id IS NOT NULL AND xhandler.domain_name(a.domain_id) = CAST(:d AS text)))"
                        + " ORDER BY a.created_at, a.id LIMIT :limit OFFSET :offset")
                .setParameter("p", principalId).setParameter("r", JpaUserProvider.blankToNull(role)).setParameter("d", domainName)
                .setParameter("limit", limit).setParameter("offset", offset).getResultList());
    }

    @Override
    public long countAssignments(Principal p, UUID principalId, String role, String domainName) {
        return ((Number) em.createNativeQuery("SELECT count(*) FROM (" + select(p) + "WHERE a." + p.column + " = :p"
                        + " AND (CAST(:r AS text) IS NULL OR r.name ILIKE '%' || CAST(:r AS text) || '%')"
                        + " AND (CAST(:d AS text) IS NULL"
                        + "      OR (CAST(:d AS text) = '' AND a.domain_id IS NULL)"
                        + "      OR (a.domain_id IS NOT NULL AND xhandler.domain_name(a.domain_id) = CAST(:d AS text)))) q")
                .setParameter("p", principalId).setParameter("r", JpaUserProvider.blankToNull(role)).setParameter("d", domainName)
                .getSingleResult()).longValue();
    }

    @Override
    public Optional<RoleAssignmentModel> getAssignment(Principal p, UUID principalId, UUID assignmentId) {
        return all(em.createNativeQuery(select(p) + "WHERE a." + p.column + " = :p AND a.id = :id")
                .setParameter("p", principalId).setParameter("id", assignmentId).getResultList()).stream().findFirst();
    }

    @Override
    public Optional<RoleAssignmentModel> findAssignment(Principal p, UUID principalId, UUID roleId, UUID domainId) {
        return all(em.createNativeQuery(select(p) + "WHERE a." + p.column + " = :p AND a.role_id = :r"
                        + " AND a.domain_id IS NOT DISTINCT FROM CAST(:d AS uuid)")
                .setParameter("p", principalId).setParameter("r", roleId).setParameter("d", domainId).getResultList())
                .stream().findFirst();
    }

    @Override
    public boolean addAssignment(Principal p, UUID id, UUID principalId, UUID roleId, UUID domainId) {
        return em.createNativeStatement("INSERT INTO xhandler." + p.table + " (id, " + p.column + ", role_id, domain_id)"
                        + " VALUES (:id, :p, :r, CAST(:d AS uuid)) ON CONFLICT DO NOTHING")
                .setParameter("id", id).setParameter("p", principalId).setParameter("r", roleId).setParameter("d", domainId)
                .execute() == 1;
    }

    @Override
    public void deleteAssignment(Principal p, UUID assignmentId) {
        em.createNativeStatement("DELETE FROM xhandler." + p.table + " WHERE id = :id").setParameter("id", assignmentId).execute();
    }

    @Override
    public List<DomainAssignment> getDomainAssignments(UUID domainId) {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("""
                        SELECT r.name, r.description, 'USER', u.id, u.username FROM xhandler.user_role a
                        JOIN xhandler.role r ON r.id = a.role_id JOIN xhandler.app_user u ON u.id = a.user_id
                        WHERE a.domain_id = :d
                        UNION ALL
                        SELECT r.name, r.description, 'GROUP', g.id, g.name FROM xhandler.group_role a
                        JOIN xhandler.role r ON r.id = a.role_id JOIN xhandler.app_group g ON g.id = a.group_id
                        WHERE a.domain_id = :d
                        ORDER BY 1, 3 DESC, 5""")
                .setParameter("d", domainId).getResultList();
        return rows.stream()
                .map(r -> new DomainAssignment((String) r[0], (String) r[1], Principal.valueOf((String) r[2]), (UUID) r[3], (String) r[4]))
                .toList();
    }

    @Override
    public long countUserAssignments(UUID roleId, UUID domainId) {
        return ((Number) em.createNativeQuery("SELECT count(*) FROM xhandler.user_role WHERE role_id = :r AND domain_id = :d")
                .setParameter("r", roleId).setParameter("d", domainId).getSingleResult()).longValue();
    }

    @Override
    public List<String> getGlobalPermissions(UUID userId) {
        @SuppressWarnings("unchecked")
        List<String> rows = em.createNativeQuery("""
                        SELECT DISTINCT rp.codename FROM xhandler.app_user u
                        JOIN (SELECT ur.role_id FROM xhandler.user_role ur WHERE ur.user_id = :u AND ur.domain_id IS NULL
                              UNION ALL
                              SELECT gr.role_id FROM xhandler.group_role gr JOIN xhandler.group_user gu ON gu.group_id = gr.group_id
                              WHERE gu.user_id = :u AND gr.domain_id IS NULL) a ON true
                        JOIN xhandler.role_permission rp ON rp.role_id = a.role_id
                        WHERE u.id = :u AND u.is_active ORDER BY rp.codename""")
                .setParameter("u", userId).getResultList();
        return rows;
    }

    @SuppressWarnings("unchecked")
    private static List<RoleAssignmentModel> all(List<?> rows) {
        return ((List<Object[]>) rows).stream()
                .map(r -> new RoleAssignmentModel((UUID) r[0], (UUID) r[1], (UUID) r[2], (String) r[3], (String) r[4], (UUID) r[5],
                        (String) r[6], Times.toInstant(r[7])))
                .toList();
    }
}
