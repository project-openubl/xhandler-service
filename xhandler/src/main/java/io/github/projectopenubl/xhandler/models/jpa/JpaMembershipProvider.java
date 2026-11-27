package io.github.projectopenubl.xhandler.models.jpa;

import io.github.projectopenubl.xhandler.models.MembershipProvider;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@ApplicationScoped
@Transactional(Transactional.TxType.MANDATORY)
public class JpaMembershipProvider implements MembershipProvider {

    private final EntityManager em;

    public JpaMembershipProvider(EntityManager em) {
        this.em = em;
    }

    @Override
    public Optional<String> getMemberRole(UUID domainId, String kind, String subject) {
        Object role = em.createNativeQuery("SELECT xhandler.member_role(:domain, :kind, :subject)")
                .setParameter("domain", domainId)
                .setParameter("kind", kind)
                .setParameter("subject", subject)
                .getSingleResult();
        return Optional.ofNullable(role).map(Object::toString);
    }

    @Override
    public void setDomain(UUID domainId) {
        em.createNativeQuery("SELECT set_config('app.domain_id', :domain, true)")
                .setParameter("domain", domainId.toString())
                .getSingleResult();
    }

    @Override
    public Optional<UUID> getDomainIdByName(String name) {
        Object id = em.createNativeQuery("SELECT xhandler.domain_id_by_name(:name)").setParameter("name", name).getSingleResult();
        return Optional.ofNullable((UUID) id);
    }

    @Override
    public List<MemberDomain> getDomainsOf(String kind, String subject) {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("SELECT id, name, description, role FROM xhandler.domains_of(:kind, :subject)")
                .setParameter("kind", kind)
                .setParameter("subject", subject)
                .getResultList();
        return rows.stream().map(r -> new MemberDomain((UUID) r[0], (String) r[1], (String) r[2], (String) r[3])).toList();
    }
}
