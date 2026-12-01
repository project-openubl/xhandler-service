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
    public List<VisibleDomain> getVisibleDomains(boolean all, java.util.Collection<UUID> ids) {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery(
                        "SELECT id, name, description, status, cast(labels AS text), created_at, updated_at"
                                + " FROM xhandler.visible_domains(:all, CAST(:ids AS uuid[]))")
                .setParameter("all", all)
                .setParameter("ids", ids.stream().map(UUID::toString).toArray(String[]::new))
                .getResultList();
        return rows.stream().map(r -> new VisibleDomain((UUID) r[0], (String) r[1], (String) r[2], (String) r[3], labels((String) r[4]),
                instant(r[5]), instant(r[6]))).toList();
    }

    private static java.util.Map<String, String> labels(String json) {
        if (json == null || json.isEmpty()) {
            return java.util.Map.of();
        }
        try {
            return LABELS_JSON.readValue(json, new tools.jackson.core.type.TypeReference<java.util.Map<String, String>>() {});
        } catch (tools.jackson.core.JacksonException e) {
            throw new IllegalStateException(e);
        }
    }

    private static java.time.Instant instant(Object value) {
        return switch (value) {
            case null -> null;
            case java.time.Instant i -> i;
            case java.time.OffsetDateTime o -> o.toInstant();
            case java.sql.Timestamp t -> t.toInstant();
            default -> throw new IllegalStateException("not a timestamp: " + value.getClass());
        };
    }

    private static final tools.jackson.databind.ObjectMapper LABELS_JSON = tools.jackson.databind.json.JsonMapper.builder().build();

    static List<String> split(String codenames) {
        if (codenames == null || codenames.isEmpty()) {
            return List.of();
        }
        return List.of(codenames.split(","));
    }
}
