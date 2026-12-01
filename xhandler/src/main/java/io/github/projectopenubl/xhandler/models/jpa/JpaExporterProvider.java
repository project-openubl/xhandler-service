package io.github.projectopenubl.xhandler.models.jpa;

import io.github.projectopenubl.xhandler.models.ExporterProvider;
import io.github.projectopenubl.xhandler.models.jpa.filters.Filters;
import io.github.projectopenubl.xhandler.models.jpa.filters.QueryExpression;
import io.github.projectopenubl.xhandler.models.jpa.filters.Sql;
import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import io.github.projectopenubl.xhandler.utils.Times;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@ApplicationScoped
@Transactional(Transactional.TxType.MANDATORY)
public class JpaExporterProvider implements ExporterProvider {

    private static final String EXPORTER_COLUMNS = "id, domain_id, name, created_at, updated_at";
    private static final String EXPORT_COLUMNS = "id, exporter_id, status, cast(parts AS text), documents, detail, job_id, created_at, done_at";

    /** pulp's ordering fields for exporters (the model's fields and pk). */
    private static final Map<String, String> EXPORTER_ORDERING = Map.of("name", "name", "xh_created", "created_at",
            "xh_last_updated", "updated_at", "pk", "id");
    private static final Map<String, String> EXPORT_ORDERING = Map.of("xh_created", "created_at", "pk", "id");

    private final EntityManager em;

    public JpaExporterProvider(EntityManager em) {
        this.em = em;
    }

    @Override
    public List<Exporter> list(Map<String, String> filters, String ordering, int limit, int offset) {
        Sql.Params params = new Sql.Params();
        String where = where(filters, params);
        var query = em.createNativeQuery("SELECT " + EXPORTER_COLUMNS + " FROM xhandler.exporter WHERE " + where + " ORDER BY "
                + Filters.ordering(ordering, EXPORTER_ORDERING, "-xh_created", "created_at DESC, id DESC") + " LIMIT " + limit + " OFFSET " + offset);
        params.values().forEach(query::setParameter);
        @SuppressWarnings("unchecked")
        List<Object[]> rows = query.getResultList();
        return rows.stream().map(JpaExporterProvider::exporter).toList();
    }

    @Override
    public long count(Map<String, String> filters) {
        Sql.Params params = new Sql.Params();
        var query = em.createNativeQuery("SELECT count(*) FROM xhandler.exporter WHERE " + where(filters, params));
        params.values().forEach(query::setParameter);
        return ((Number) query.getSingleResult()).longValue();
    }

    @Override
    public Optional<Exporter> get(UUID id) {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("SELECT " + EXPORTER_COLUMNS + " FROM xhandler.exporter WHERE id = :id")
                .setParameter("id", id).getResultList();
        return rows.stream().map(JpaExporterProvider::exporter).findFirst();
    }

    @Override
    public boolean add(UUID id, UUID domainId, String name) {
        return em.createNativeStatement("""
                        INSERT INTO xhandler.exporter (id, domain_id, name) VALUES (:id, :d, :n)
                        ON CONFLICT ON CONSTRAINT exporter_domain_id_name_key DO NOTHING""")
                .setParameter("id", id).setParameter("d", domainId).setParameter("n", name).execute() == 1;
    }

    @Override
    public boolean rename(UUID id, String name) {
        boolean taken = !em.createNativeQuery("SELECT 1 FROM xhandler.exporter WHERE name = :n AND id <> :id").setParameter("n", name)
                .setParameter("id", id).getResultList().isEmpty();
        if (taken) {
            return false;
        }
        em.createNativeStatement("UPDATE xhandler.exporter SET name = :n, updated_at = now() WHERE id = :id").setParameter("n", name)
                .setParameter("id", id).execute();
        return true;
    }

    @Override
    public void delete(UUID id) {
        em.createNativeStatement("DELETE FROM xhandler.exporter WHERE id = :id").setParameter("id", id).execute();
    }

    private static final io.github.projectopenubl.xhandler.models.jpa.filters.FilterSet EXPORTS =
            io.github.projectopenubl.xhandler.models.jpa.filters.FilterSet.of("id", "xhandler.domainexport")
                    .timestamps("created_at", null);

    @Override
    public List<Export> listExports(UUID exporterId, io.github.projectopenubl.xhandler.models.jpa.filters.ListQuery query, int limit, int offset) {
        io.github.projectopenubl.xhandler.models.jpa.filters.Sql.Params params = new io.github.projectopenubl.xhandler.models.jpa.filters.Sql.Params();
        String where = EXPORTS.where(query, params);
        var q = em.createNativeQuery("SELECT " + EXPORT_COLUMNS + " FROM xhandler.domain_export WHERE exporter_id = :x AND (" + where + ") ORDER BY "
                        + Filters.ordering(query.ordering(), EXPORT_ORDERING, "-xh_created", "created_at DESC, id DESC") + " LIMIT " + limit + " OFFSET " + offset)
                .setParameter("x", exporterId);
        params.values().forEach(q::setParameter);
        @SuppressWarnings("unchecked")
        List<Object[]> rows = q.getResultList();
        return rows.stream().map(JpaExporterProvider::export).toList();
    }

    @Override
    public long countExports(UUID exporterId, io.github.projectopenubl.xhandler.models.jpa.filters.ListQuery query) {
        io.github.projectopenubl.xhandler.models.jpa.filters.Sql.Params params = new io.github.projectopenubl.xhandler.models.jpa.filters.Sql.Params();
        var q = em.createNativeQuery("SELECT count(*) FROM xhandler.domain_export WHERE exporter_id = :x AND (" + EXPORTS.where(query, params) + ")")
                .setParameter("x", exporterId);
        params.values().forEach(q::setParameter);
        return ((Number) q.getSingleResult()).longValue();
    }

    @Override
    public Optional<Export> getExport(UUID exporterId, UUID exportId) {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("SELECT " + EXPORT_COLUMNS + " FROM xhandler.domain_export WHERE exporter_id = :x AND id = :id")
                .setParameter("x", exporterId).setParameter("id", exportId).getResultList();
        return rows.stream().map(JpaExporterProvider::export).findFirst();
    }

    @Override
    public Optional<Export> lastExport(UUID exporterId) {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("SELECT " + EXPORT_COLUMNS
                        + " FROM xhandler.domain_export WHERE exporter_id = :x AND status = 'done' ORDER BY done_at DESC, id DESC LIMIT 1")
                .setParameter("x", exporterId).getResultList();
        return rows.stream().map(JpaExporterProvider::export).findFirst();
    }

    @Override
    public void addExport(UUID id, UUID domainId, UUID exporterId, String requestedBy) {
        em.createNativeStatement("INSERT INTO xhandler.domain_export (id, domain_id, exporter_id, requested_by) VALUES (:id, :d, :x, :by)")
                .setParameter("id", id).setParameter("d", domainId).setParameter("x", exporterId).setParameter("by", requestedBy).execute();
    }

    @Override
    public void setExportTask(UUID id, UUID taskId) {
        em.createNativeStatement("UPDATE xhandler.domain_export SET job_id = :j WHERE id = :id").setParameter("j", taskId).setParameter("id", id)
                .execute();
    }

    @Override
    public boolean deleteExport(UUID exporterId, UUID exportId) {
        return em.createNativeStatement("DELETE FROM xhandler.domain_export WHERE exporter_id = :x AND id = :id").setParameter("x", exporterId)
                .setParameter("id", exportId).execute() == 1;
    }

    private static String where(Map<String, String> filters, Sql.Params params) {
        List<String> clauses = new ArrayList<>();
        filters.forEach((key, value) -> {
            if (value == null) {
                return;
            }
            clauses.add("q".equals(key) ? QueryExpression.toSql(value, (k, v) -> term(k, v, params)) : term(key, value, params));
        });
        return clauses.isEmpty() ? "TRUE" : String.join(" AND ", clauses);
    }

    /** pulp's ExporterViewSet filters (name lookups and the base filters), as SQL. */
    private static String term(String key, String value, Sql.Params params) {
        if (key.startsWith("name")) {
            String sql = Filters.text("name", key.substring("name".length()), value, params, "name");
            if (sql != null) {
                return sql;
            }
        }
        return switch (key) {
            case "xh_id__in" -> Filters.inIds("id", Filters.uuids(value, key), params);
            case "prn__in" -> Filters.inIds("id", Filters.prns(value, "xhandler.exporter", key), params);
            case "xh_href__in" -> Filters.inIds("id", Filters.hrefs(value, "xhandler.exporter", key), params);
            default -> throw ApiException.field("q", "El filtro '" + key + "' no existe.");
        };
    }

    private static Exporter exporter(Object[] r) {
        return new Exporter((UUID) r[0], (UUID) r[1], (String) r[2], Times.toInstant(r[3]), Times.toInstant(r[4]));
    }

    private static Export export(Object[] r) {
        return new Export((UUID) r[0], (UUID) r[1], (String) r[2], (String) r[3], r[4] == null ? null : ((Number) r[4]).intValue(), (String) r[5],
                (UUID) r[6], Times.toInstant(r[7]), Times.toInstant(r[8]));
    }
}
