package io.github.projectopenubl.xhandler.models.jpa;

import io.github.projectopenubl.xhandler.models.CatalogProvider;
import io.github.projectopenubl.xhandler.utils.Times;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@ApplicationScoped
@Transactional(Transactional.TxType.MANDATORY)
public class JpaCatalogProvider implements CatalogProvider {

    private final EntityManager em;

    public JpaCatalogProvider(EntityManager em) {
        this.em = em;
    }

    /** Catalog entries' filterset: {@code search} over the values people look for, key lookups, timestamps. */
    static final io.github.projectopenubl.xhandler.models.jpa.filters.FilterSet ENTRIES = io.github.projectopenubl.xhandler.models.jpa.filters.FilterSet.of("id", null)
            .custom("search", (v, p) -> {
                // Searches values people look for (not JSON keys): key, name, description, document, plate, address
                String like = p.add("%" + v.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%");
                return "(key ILIKE " + like + " OR data ->> 'nombre' ILIKE " + like + " OR data ->> 'descripcion' ILIKE " + like
                        + " OR data ->> 'numero_documento_identidad' ILIKE " + like + " OR data ->> 'placa' ILIKE " + like
                        + " OR data ->> 'direccion' ILIKE " + like + ")";
            })
            .text("key", "key").timestamps("created_at", "updated_at").orderable("key", "key");

    @Override
    public List<CatalogRow> searchEntries(UUID companyId, String kind, io.github.projectopenubl.xhandler.models.jpa.filters.ListQuery query, int limit, int offset) {
        io.github.projectopenubl.xhandler.models.jpa.filters.Sql.Params params = new io.github.projectopenubl.xhandler.models.jpa.filters.Sql.Params();
        var q = em.createNativeQuery("SELECT id, kind, key, CAST(data AS text), created_at, updated_at FROM xhandler.catalog_entry WHERE company_id = "
                + params.add(companyId) + " AND kind = " + params.add(kind) + " AND deleted_at IS NULL AND (" + ENTRIES.where(query, params)
                + ") ORDER BY " + ENTRIES.orderBy(query, "key", "id") + " LIMIT " + limit + " OFFSET " + offset);
        params.values().forEach(q::setParameter);
        @SuppressWarnings("unchecked")
        List<Object[]> rows = q.getResultList();
        return rows.stream().map(JpaCatalogProvider::row).toList();
    }

    @Override
    public long countEntries(UUID companyId, String kind, io.github.projectopenubl.xhandler.models.jpa.filters.ListQuery query) {
        io.github.projectopenubl.xhandler.models.jpa.filters.Sql.Params params = new io.github.projectopenubl.xhandler.models.jpa.filters.Sql.Params();
        return io.github.projectopenubl.xhandler.models.jpa.filters.ListSql.count(em, "xhandler.catalog_entry", "company_id = " + params.add(companyId) + " AND kind = " + params.add(kind)
                + " AND deleted_at IS NULL", params, ENTRIES, query);
    }

    @Override
    public Optional<CatalogRow> getEntry(UUID companyId, String kind, UUID id) {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("SELECT id, kind, key, CAST(data AS text), created_at, updated_at FROM xhandler.catalog_entry "
                        + "WHERE id = :id AND company_id = :c AND kind = :k AND deleted_at IS NULL")
                .setParameter("id", id).setParameter("c", companyId).setParameter("k", kind).getResultList();
        return rows.stream().findFirst().map(JpaCatalogProvider::row);
    }

    @Override
    public Optional<CatalogRow> getEntryByKey(UUID companyId, String kind, String key) {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("SELECT id, kind, key, CAST(data AS text), created_at, updated_at FROM xhandler.catalog_entry "
                        + "WHERE company_id = :c AND kind = :k AND key = :key AND deleted_at IS NULL")
                .setParameter("c", companyId).setParameter("k", kind).setParameter("key", key).getResultList();
        return rows.stream().findFirst().map(JpaCatalogProvider::row);
    }

    @Override
    public void addEntry(UUID id, UUID domainId, UUID companyId, String kind, String key, String data, String deviceId) {
        em.createNativeStatement("""
                        INSERT INTO xhandler.catalog_entry (id, domain_id, company_id, kind, key, data, device_id)
                        VALUES (:id, :t, :c, :k, :key, CAST(:data AS jsonb), :device)""")
                .setParameter("id", id).setParameter("t", domainId).setParameter("c", companyId).setParameter("k", kind)
                .setParameter("key", key).setParameter("data", data)
                .setParameter("device", deviceId)
                .execute();
    }

    @Override
    public void updateEntry(UUID id, String key, String data) {
        em.createNativeStatement("UPDATE xhandler.catalog_entry SET key = :key, data = CAST(:data AS jsonb), updated_at = now() WHERE id = :id")
                .setParameter("key", key).setParameter("data", data).setParameter("id", id).execute();
    }

    @Override
    public void deleteEntry(UUID id) {
        em.createNativeStatement("UPDATE xhandler.catalog_entry SET deleted_at = now(), updated_at = now() WHERE id = :id")
                .setParameter("id", id).execute();
    }

    @Override
    public void flush() {
        em.flush();
    }


    private static CatalogRow row(Object[] r) {
        return new CatalogRow((UUID) r[0], (String) r[1], (String) r[2], (String) r[3], Times.toInstant(r[4]), Times.toInstant(r[5]));
    }
}
