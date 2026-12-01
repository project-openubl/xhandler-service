package io.github.projectopenubl.xhandler.models.jpa;

import io.github.projectopenubl.xhandler.models.MembershipProvider;
import io.github.projectopenubl.xhandler.models.jpa.filters.Filters;
import io.github.projectopenubl.xhandler.models.jpa.filters.QueryExpression;
import io.github.projectopenubl.xhandler.models.jpa.filters.Sql;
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
    public List<VisibleDomain> searchDomains(DomainSearch search, int offset, int limit) {
        Sql.Params params = new Sql.Params();
        String where = domainWhere(search, params);
        String order = Filters.ordering(search.ordering(), DOMAIN_ORDERING, "-xh_created", "created_at DESC, id DESC");
        var query = em.createNativeQuery("SELECT id, name, description, cast(labels AS text), redirect_to_object_storage, created_at, updated_at"
                + " FROM xhandler.domain_list WHERE " + where + " ORDER BY " + order + " LIMIT " + limit + " OFFSET " + offset);
        params.values().forEach(query::setParameter);
        @SuppressWarnings("unchecked")
        List<Object[]> rows = query.getResultList();
        return rows.stream().map(r -> new VisibleDomain((UUID) r[0], (String) r[1], (String) r[2], labels((String) r[3]), (Boolean) r[4],
                instant(r[5]), instant(r[6]))).toList();
    }

    @Override
    public long countDomains(DomainSearch search) {
        Sql.Params params = new Sql.Params();
        var query = em.createNativeQuery("SELECT count(*) FROM xhandler.domain_list WHERE " + domainWhere(search, params));
        params.values().forEach(query::setParameter);
        return ((Number) query.getSingleResult()).longValue();
    }

    @Override
    public Optional<String> getDomainName(UUID id) {
        return Optional.ofNullable((String) em.createNativeQuery("SELECT xhandler.domain_name_by_id(:id)").setParameter("id", id).getSingleResult());
    }

    /** pulp's DomainViewSet ordering fields (the model's fields and pk). */
    private static final java.util.Map<String, String> DOMAIN_ORDERING = java.util.Map.of(
            "name", "name", "description", "description", "xh_created", "created_at", "xh_last_updated", "updated_at", "pk", "id");

    private static String domainWhere(DomainSearch search, Sql.Params params) {
        List<String> clauses = new java.util.ArrayList<>();
        if (!search.all()) {
            clauses.add(Filters.inIds("id", List.copyOf(search.ids()), params));
        }
        for (java.util.Map.Entry<String, String> filter : search.filters().entrySet()) {
            if (filter.getValue() == null) {
                continue;
            }
            if ("q".equals(filter.getKey())) {
                clauses.add(QueryExpression.toSql(filter.getValue(), (k, v) -> domainTerm(k, v, params)));
            } else {
                clauses.add(domainTerm(filter.getKey(), filter.getValue(), params));
            }
        }
        return clauses.isEmpty() ? "TRUE" : String.join(" AND ", clauses);
    }

    /** One of pulp's DomainFilter filters, as SQL; an unknown one is a 400 on {@code q}. */
    private static String domainTerm(String key, String value, Sql.Params params) {
        if (key.startsWith("name")) {
            String sql = Filters.text("name", key.substring("name".length()), value, params, "name");
            if (sql != null) {
                return sql;
            }
        }
        return switch (key) {
            case "xh_label_select" -> Filters.labels("labels", value, params, key);
            case "xh_id__in" -> Filters.inIds("id", Filters.uuids(value, key), params);
            case "prn__in" -> Filters.inIds("id", Filters.prns(value, "xhandler.domain", key), params);
            case "xh_href__in" -> Filters.inIds("id", Filters.hrefs(value, "xhandler.domain", key), params);
            default -> throw io.github.projectopenubl.xhandler.resources.exceptions.ApiException.field("q",
                    "El filtro '" + key + "' no existe.");
        };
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
