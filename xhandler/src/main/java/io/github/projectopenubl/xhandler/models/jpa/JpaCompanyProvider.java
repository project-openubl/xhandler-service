package io.github.projectopenubl.xhandler.models.jpa;

import java.util.List;
import io.github.projectopenubl.xhandler.models.*;
import io.github.projectopenubl.xhandler.models.jpa.entities.CompanyEntity;
import io.github.projectopenubl.xhandler.models.jpa.repositories.CompanyRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.LockModeType;
import jakarta.transaction.Transactional;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

@ApplicationScoped
@Transactional(Transactional.TxType.MANDATORY)
public class JpaCompanyProvider implements CompanyProvider {

    private final CompanyRepository repository;

    public JpaCompanyProvider(CompanyRepository repository) {
        this.repository = repository;
    }

    @Override
    public CompanyModel newCompany(UUID id) {
        CompanyEntity entity = new CompanyEntity();
        entity.setId(id);
        return new CompanyAdapter(entity);
    }

    @Override
    public void persist(CompanyModel company) {
        repository.persist(CompanyAdapter.toEntity(company));
    }

    @Override
    public void delete(CompanyModel company) {
        repository.delete(CompanyAdapter.toEntity(company));
    }

    @Override
    public CompanyModel addCompany(UUID id, Consumer<CompanyModel> init) {
        CompanyEntity entity = new CompanyEntity();
        entity.setId(id);
        CompanyModel model = new CompanyAdapter(entity);
        init.accept(model);
        repository.persist(entity);
        return model;
    }

    @Override
    public Optional<CompanyModel> getCompany(UUID id) {
        return repository.findByIdOptional(id).map(CompanyAdapter::new);
    }

    @Override
    public Optional<CompanyModel> getCompanyForUpdate(UUID id) {
        return repository.findByIdOptional(id, LockModeType.PESSIMISTIC_WRITE).map(CompanyAdapter::new);
    }

    @Override
    public Optional<CompanyModel> getCompanyForShare(UUID id) {
        return repository.findByIdOptional(id, LockModeType.PESSIMISTIC_READ).map(CompanyAdapter::new);
    }

    @Override
    public void refresh(CompanyModel company) {
        repository.getEntityManager().refresh(CompanyAdapter.toEntity(company));
    }

    @Override
    public void flush() {
        repository.flush();
    }

    @Override
    public long countCompanies() {
        return repository.count();
    }

    @Override
    public List<CompanyModel> getCompanies(int offset, int limit) {
        return wrap(repository.find("deletedAt is null order by createdAt").range(offset, offset + limit - 1).list());
    }

    @Override
    public long countLiveCompanies() {
        return repository.count("deletedAt is null");
    }

    @Override
    public boolean isBusy(UUID companyId) {
        Object busy = repository.getEntityManager()
                .createNativeQuery("""
                        SELECT EXISTS (SELECT 1 FROM xhandler.document WHERE company_id = :c
                                         AND status IN ('pending_send', 'in_progress', 'unknown', 'voiding'))
                            OR EXISTS (SELECT 1 FROM xhandler.job j WHERE j.state IN ('waiting', 'running', 'canceling') AND (
                                   j.args ->> 'document_id' IN (SELECT CAST(id AS text) FROM xhandler.document WHERE company_id = :c)
                                OR j.args ->> 'report_id' IN (SELECT CAST(id AS text) FROM xhandler.report WHERE company_id = :c)
                                OR j.args ->> 'sire_period_id' IN (SELECT CAST(id AS text) FROM xhandler.sire_period WHERE company_id = :c)))""")
                .setParameter("c", companyId)
                .getSingleResult();
        return (Boolean) busy;
    }

    @Override
    @SuppressWarnings("unchecked")
    public List<String> getFileRefs(UUID domainId, UUID companyId) {
        return repository.getEntityManager().createNativeQuery("SELECT * FROM xhandler.company_file_refs(:t, :c)")
                .setParameter("t", domainId).setParameter("c", companyId).getResultList();
    }

    @Override
    @SuppressWarnings("unchecked")
    public List<String> getKeyRefs(UUID domainId, UUID companyId) {
        return repository.getEntityManager().createNativeQuery("SELECT * FROM xhandler.company_key_refs(:t, :c)")
                .setParameter("t", domainId).setParameter("c", companyId).getResultList();
    }

    @Override
    public String purgeCompany(UUID domainId, UUID companyId) {
        return String.valueOf(repository.getEntityManager()
                .createNativeQuery("SELECT cast(xhandler.purge_company(:t, :c) AS text)")
                .setParameter("t", domainId).setParameter("c", companyId).getSingleResult());
    }

    @Override
    public int countRecentFailedVerifications(String ruc) {
        Object failures = repository.getEntityManager()
                .createNativeQuery("SELECT xhandler.recent_failed_verifications(:ruc, interval '1 hour')")
                .setParameter("ruc", ruc)
                .getSingleResult();
        return ((Number) failures).intValue();
    }

    @Override
    public void recordFailedVerification(String ruc) {
        repository.getEntityManager().createNativeQuery("SELECT xhandler.record_failed_verification(:ruc)")
                .setParameter("ruc", ruc)
                .getSingleResult();
    }


    private static List<CompanyModel> wrap(List<CompanyEntity> entities) {
        return entities.stream().map(e -> (CompanyModel) new CompanyAdapter(e)).toList();
    }

    /** pulp's ordering fields for companies (the model's fields and pk). */
    private static final java.util.Map<String, String> COMPANY_ORDERING = java.util.Map.of("ruc", "ruc", "razon_social", "razon_social",
            "sunat_env", "sunat_env", "xh_created", "created_at", "xh_last_updated", "updated_at", "pk", "id");

    @Override
    public List<CompanyModel> searchCompanies(io.github.projectopenubl.xhandler.models.jpa.filters.ListQuery query, java.util.Set<UUID> only,
            int offset, int limit) {
        io.github.projectopenubl.xhandler.models.jpa.filters.Sql.Params params = new io.github.projectopenubl.xhandler.models.jpa.filters.Sql.Params();
        var q = repository.getEntityManager().createNativeQuery("SELECT id FROM xhandler.company WHERE " + companyWhere(query, only, params)
                + " ORDER BY " + query.orderBy(COMPANY_ORDERING, "xh_created", "id") + " LIMIT " + limit + " OFFSET " + offset);
        params.values().forEach(q::setParameter);
        @SuppressWarnings("unchecked")
        List<UUID> ids = q.getResultList();
        if (ids.isEmpty()) {
            return List.of();
        }
        java.util.Map<UUID, CompanyEntity> byId = new java.util.HashMap<>();
        repository.find("id in ?1", ids).list().forEach(e -> byId.put(e.getId(), e));
        return ids.stream().map(byId::get).filter(java.util.Objects::nonNull).map(e -> (CompanyModel) new CompanyAdapter(e)).toList();
    }

    @Override
    public long countCompanies(io.github.projectopenubl.xhandler.models.jpa.filters.ListQuery query, java.util.Set<UUID> only) {
        io.github.projectopenubl.xhandler.models.jpa.filters.Sql.Params params = new io.github.projectopenubl.xhandler.models.jpa.filters.Sql.Params();
        var q = repository.getEntityManager().createNativeQuery("SELECT count(*) FROM xhandler.company WHERE " + companyWhere(query, only, params));
        params.values().forEach(q::setParameter);
        return ((Number) q.getSingleResult()).longValue();
    }

    private static String companyWhere(io.github.projectopenubl.xhandler.models.jpa.filters.ListQuery query, java.util.Set<UUID> only,
            io.github.projectopenubl.xhandler.models.jpa.filters.Sql.Params params) {
        String where = "deleted_at IS NULL AND (" + query.where(params, (k, v) -> companyTerm(k, v, params)) + ")";
        return only == null ? where : where + " AND " + io.github.projectopenubl.xhandler.models.jpa.filters.Filters.inIds("id", List.copyOf(only), params);
    }

    /** The companies' filterset (RUC and razón social lookups, environment, active) and pulp's base filters, as SQL. */
    private static String companyTerm(String key, String value, io.github.projectopenubl.xhandler.models.jpa.filters.Sql.Params params) {
        for (String field : List.of("ruc", "razon_social")) {
            if (key.equals(field) || key.startsWith(field + "__")) {
                String sql = io.github.projectopenubl.xhandler.models.jpa.filters.Filters.text(field, key.substring(field.length()), value, params, field);
                if (sql != null) {
                    return sql;
                }
            }
        }
        return switch (key) {
            case "sunat_env" -> "sunat_env = " + params.add(value);
            case "active" -> "active = " + params.add(Boolean.parseBoolean(value));
            case "xh_id__in" -> io.github.projectopenubl.xhandler.models.jpa.filters.Filters.inIds("id",
                    io.github.projectopenubl.xhandler.models.jpa.filters.Filters.uuids(value, key), params);
            case "prn__in" -> io.github.projectopenubl.xhandler.models.jpa.filters.Filters.inIds("id",
                    io.github.projectopenubl.xhandler.models.jpa.filters.Filters.prns(value, "xhandler.company", key), params);
            case "xh_href__in" -> io.github.projectopenubl.xhandler.models.jpa.filters.Filters.inIds("id",
                    io.github.projectopenubl.xhandler.models.jpa.filters.Filters.hrefs(value, "xhandler.company", key), params);
            default -> throw io.github.projectopenubl.xhandler.resources.exceptions.ApiException.field("q", "El filtro '" + key + "' no existe.");
        };
    }
}
