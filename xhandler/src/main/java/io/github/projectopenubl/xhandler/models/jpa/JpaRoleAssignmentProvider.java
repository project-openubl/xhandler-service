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
                + " CASE WHEN a.domain_id IS NULL THEN NULL ELSE xhandler.domain_name(a.domain_id) END, a.content_type, a.object_id, a.created_at"
                + " FROM xhandler." + p.table + " a JOIN xhandler.role r ON r.id = a.role_id ";
    }

    @Override
    public List<RoleAssignmentModel> getAssignments(Principal p, UUID principalId) {
        return all(em.createNativeQuery(select(p) + "WHERE a." + p.column + " = :p ORDER BY a.created_at, a.id")
                .setParameter("p", principalId).getResultList());
    }

    @Override
    public Optional<RoleAssignmentModel> getAssignment(Principal p, UUID principalId, UUID assignmentId) {
        return all(em.createNativeQuery(select(p) + "WHERE a." + p.column + " = :p AND a.id = :id")
                .setParameter("p", principalId).setParameter("id", assignmentId).getResultList()).stream().findFirst();
    }

    @Override
    public boolean addAssignment(Principal p, UUID id, UUID principalId, UUID roleId, UUID domainId, String contentType, String objectId) {
        return em.createNativeStatement("INSERT INTO xhandler." + p.table + " (id, " + p.column + ", role_id, domain_id, content_type, object_id)"
                        + " VALUES (:id, :p, :r, CAST(:d AS uuid), CAST(:t AS text), CAST(:o AS text)) ON CONFLICT DO NOTHING")
                .setParameter("id", id).setParameter("p", principalId).setParameter("r", roleId).setParameter("d", domainId)
                .setParameter("t", contentType).setParameter("o", objectId).execute() == 1;
    }

    @Override
    public List<ObjectRole> getObjectRoles(String contentType, String objectId) {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("""
                        SELECT r.name, 'user', u.username FROM xhandler.user_role a
                          JOIN xhandler.role r ON r.id = a.role_id JOIN xhandler.app_user u ON u.id = a.user_id
                         WHERE a.content_type = :t AND a.object_id = :o
                        UNION ALL
                        SELECT r.name, 'group', g.name FROM xhandler.group_role a
                          JOIN xhandler.role r ON r.id = a.role_id JOIN xhandler.app_group g ON g.id = a.group_id
                         WHERE a.content_type = :t AND a.object_id = :o
                        ORDER BY 1, 3""")
                .setParameter("t", contentType).setParameter("o", objectId).getResultList();
        return rows.stream().map(r -> new ObjectRole((String) r[0], "user".equals(r[1]) ? Principal.USER : Principal.GROUP, (String) r[2]))
                .toList();
    }

    @Override
    public boolean deleteObjectAssignment(Principal p, UUID principalId, UUID roleId, String contentType, String objectId) {
        return em.createNativeStatement("DELETE FROM xhandler." + p.table + " WHERE " + p.column
                        + " = :p AND role_id = :r AND content_type = :t AND object_id = :o")
                .setParameter("p", principalId).setParameter("r", roleId).setParameter("t", contentType).setParameter("o", objectId)
                .execute() > 0;
    }

    @Override
    public void deleteAssignment(Principal p, UUID assignmentId) {
        em.createNativeStatement("DELETE FROM xhandler." + p.table + " WHERE id = :id").setParameter("id", assignmentId).execute();
    }

    @Override
    public Optional<String> getObjectDomainName(String contentType, UUID objectId) {
        return Optional.ofNullable((String) em.createNativeQuery("SELECT xhandler.object_domain_name(:t, :o)")
                .setParameter("t", contentType).setParameter("o", objectId).getSingleResult());
    }

    @Override
    public List<Grant> getGrants(UUID userId) {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("""
                        SELECT rp.codename, p.content_type, a.domain_id, a.content_type, a.object_id FROM xhandler.app_user u
                        JOIN (SELECT ur.role_id, ur.domain_id, ur.content_type, ur.object_id FROM xhandler.user_role ur WHERE ur.user_id = :u
                              UNION ALL
                              SELECT gr.role_id, gr.domain_id, gr.content_type, gr.object_id FROM xhandler.group_role gr
                              JOIN xhandler.group_user gu ON gu.group_id = gr.group_id WHERE gu.user_id = :u) a ON true
                        JOIN xhandler.role_permission rp ON rp.role_id = a.role_id
                        JOIN xhandler.permission p ON p.codename = rp.codename
                        WHERE u.id = :u AND u.is_active""")
                .setParameter("u", userId).getResultList();
        return rows.stream().map(r -> new Grant((String) r[0], (String) r[1], (UUID) r[2], (String) r[3], (String) r[4])).toList();
    }

    @SuppressWarnings("unchecked")
    private static List<RoleAssignmentModel> all(List<?> rows) {
        return ((List<Object[]>) rows).stream()
                .map(r -> new RoleAssignmentModel((UUID) r[0], (UUID) r[1], (UUID) r[2], (String) r[3], (String) r[4], (UUID) r[5],
                        (String) r[6], (String) r[7], (String) r[8], Times.toInstant(r[9])))
                .toList();
    }
}
