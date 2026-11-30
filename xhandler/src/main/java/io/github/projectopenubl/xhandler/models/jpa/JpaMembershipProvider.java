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
    public List<String> getDomainPermissions(UUID domainId, UUID userId) {
        Object codenames = em.createNativeQuery("SELECT array_to_string(xhandler.domain_permissions(:domain, :user), ',')")
                .setParameter("domain", domainId)
                .setParameter("user", userId)
                .getSingleResult();
        return split((String) codenames);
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
    public List<MemberDomain> getDomainsOf(UUID userId) {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery(
                        "SELECT id, name, description, status, array_to_string(permissions, ',') FROM xhandler.domains_of(:user)")
                .setParameter("user", userId)
                .getResultList();
        return rows.stream().map(r -> new MemberDomain((UUID) r[0], (String) r[1], (String) r[2], (String) r[3], split((String) r[4]))).toList();
    }

    static List<String> split(String codenames) {
        if (codenames == null || codenames.isEmpty()) {
            return List.of();
        }
        return List.of(codenames.split(","));
    }
}
