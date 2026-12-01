package io.github.projectopenubl.xhandler.models.jpa;

import java.util.Map;
import java.util.List;
import java.util.HashMap;
import io.github.projectopenubl.xhandler.models.*;
import io.github.projectopenubl.xhandler.models.jpa.entities.JobEntity;
import io.github.projectopenubl.xhandler.models.jpa.repositories.JobRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.LockModeType;
import jakarta.transaction.Transactional;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

@ApplicationScoped
@Transactional(Transactional.TxType.MANDATORY)
public class JpaJobProvider implements JobProvider {

    private final JobRepository repository;

    public JpaJobProvider(JobRepository repository) {
        this.repository = repository;
    }

    @Override
    public JobModel newJob(UUID id) {
        JobEntity entity = new JobEntity();
        entity.setId(id);
        return new JobAdapter(entity);
    }

    @Override
    public void persist(JobModel job) {
        repository.persist(JobAdapter.toEntity(job));
    }

    @Override
    public void delete(JobModel job) {
        repository.delete(JobAdapter.toEntity(job));
    }

    @Override
    public JobModel addJob(UUID id, Consumer<JobModel> init) {
        JobEntity entity = new JobEntity();
        entity.setId(id);
        JobModel model = new JobAdapter(entity);
        init.accept(model);
        repository.persist(entity);
        return model;
    }

    @Override
    public Optional<JobModel> getJob(UUID id) {
        return repository.findByIdOptional(id).map(JobAdapter::new);
    }

    @Override
    public Optional<JobModel> getJobForUpdate(UUID id) {
        return repository.findByIdOptional(id, LockModeType.PESSIMISTIC_WRITE).map(JobAdapter::new);
    }

    @Override
    public Optional<JobModel> getJobForShare(UUID id) {
        return repository.findByIdOptional(id, LockModeType.PESSIMISTIC_READ).map(JobAdapter::new);
    }

    @Override
    public void refresh(JobModel job) {
        repository.getEntityManager().refresh(JobAdapter.toEntity(job));
    }

    @Override
    public void flush() {
        repository.flush();
    }

    @Override
    public List<JobModel> getJobs(String state, String name, int offset, int limit) {
        StringBuilder query = new StringBuilder("1 = 1");
        Map<String, Object> params = new HashMap<>();
        if (state != null) {
            query.append(" and state = :state");
            params.put("state", state);
        }
        if (name != null) {
            query.append(" and name = :name");
            params.put("name", name);
        }
        query.append(" order by createdAt desc");
        return wrap(repository.find(query.toString(), params).range(offset, offset + limit - 1).list());
    }

    @Override
    public long countJobs(String state, String name) {
        StringBuilder query = new StringBuilder("1 = 1");
        Map<String, Object> params = new HashMap<>();
        if (state != null) {
            query.append(" and state = :state");
            params.put("state", state);
        }
        if (name != null) {
            query.append(" and name = :name");
            params.put("name", name);
        }
        return repository.count(query.toString(), params);
    }

    @Override
    public String cancelDomainJob(UUID jobId) {
        Object state = repository.getEntityManager().createNativeQuery("SELECT xhandler.cancel_domain_job(:id)")
                .setParameter("id", jobId)
                .getSingleResult();
        return state == null ? null : state.toString();
    }

    @Override
    public long countActiveJobs(String endpoint) {
        return repository.count("endpoint = ?1 and state in ('waiting', 'running')", endpoint);
    }

    private static List<JobModel> wrap(List<JobEntity> entities) {
        return entities.stream().map(e -> (JobModel) new JobAdapter(e)).toList();
    }

    private static final java.util.Set<String> ORDERABLE = java.util.Set.of("created_at", "updated_at", "state", "name", "logging_cid",
            "started_at", "finished_at", "unblocked_at");

    @Override
    public List<JobModel> searchTasks(io.github.projectopenubl.xhandler.models.TaskFilter filter, int offset, int limit) {
        java.util.Map<String, Object> params = new java.util.HashMap<>();
        String where = where(filter, params);
        StringBuilder order = new StringBuilder();
        for (String term : filter.ordering()) {
            boolean desc = term.startsWith("-");
            String column = desc ? term.substring(1) : term;
            if (ORDERABLE.contains(column)) {
                order.append(order.isEmpty() ? "" : ", ").append(column).append(desc ? " DESC" : " ASC");
            }
        }
        // pulp's StableOrderingFilter: newest first as the last word
        order.append(order.isEmpty() ? "" : ", ").append("created_at DESC, id DESC");
        var query = repository.getEntityManager().createNativeQuery(
                "SELECT * FROM xhandler.job WHERE " + where + " ORDER BY " + order + " LIMIT :lim OFFSET :off", JobEntity.class);
        params.forEach(query::setParameter);
        query.setParameter("lim", limit).setParameter("off", offset);
        @SuppressWarnings("unchecked")
        List<JobEntity> rows = query.getResultList();
        return wrap(rows);
    }

    @Override
    public long countTasks(io.github.projectopenubl.xhandler.models.TaskFilter filter) {
        java.util.Map<String, Object> params = new java.util.HashMap<>();
        var query = repository.getEntityManager().createNativeQuery("SELECT count(*) FROM xhandler.job WHERE " + where(filter, params));
        params.forEach(query::setParameter);
        return ((Number) query.getSingleResult()).longValue();
    }

    private static String where(io.github.projectopenubl.xhandler.models.TaskFilter f, java.util.Map<String, Object> params) {
        List<String> clauses = new java.util.ArrayList<>(List.of("true"));
        if (!f.ids().isEmpty()) {
            clauses.add("id = ANY (CAST(:ids AS uuid[]))");
            params.put("ids", f.ids().stream().map(UUID::toString).toArray(String[]::new));
        }
        if (!f.states().isEmpty()) {
            clauses.add("state = ANY (CAST(:states AS text[]))");
            params.put("states", f.states().toArray(String[]::new));
        }
        if (!f.stateNot().isEmpty()) {
            clauses.add("NOT (state = ANY (CAST(:stateNot AS text[])))");
            params.put("stateNot", f.stateNot().toArray(String[]::new));
        }
        if (!f.names().isEmpty()) {
            clauses.add("name = ANY (CAST(:names AS text[]))");
            params.put("names", f.names().toArray(String[]::new));
        }
        if (f.nameContains() != null) {
            clauses.add("strpos(name, :nameContains) > 0");
            params.put("nameContains", f.nameContains());
        }
        if (!f.nameNot().isEmpty()) {
            clauses.add("NOT (name = ANY (CAST(:nameNot AS text[])))");
            params.put("nameNot", f.nameNot().toArray(String[]::new));
        }
        if (f.loggingCid() != null) {
            clauses.add("correlation_id = :cid");
            params.put("cid", f.loggingCid());
        }
        if (f.loggingCidContains() != null) {
            clauses.add("strpos(correlation_id, :cidContains) > 0");
            params.put("cidContains", f.loggingCidContains());
        }
        int i = 0;
        for (var bound : f.bounds()) {
            String name = "b" + i++;
            clauses.add(bound.column() + " " + bound.op() + " :" + name);
            params.put(name, bound.value());
        }
        if (!f.reservedAny().isEmpty()) {
            // a resource reserved either way: exclusive or shared
            List<String> both = new java.util.ArrayList<>(f.reservedAny());
            f.reservedAny().forEach(r -> both.add("shared:" + r));
            clauses.add("reserved_resources && CAST(:reserved AS text[])");
            params.put("reserved", both.toArray(String[]::new));
        }
        if (!f.exclusiveAny().isEmpty()) {
            clauses.add("reserved_resources && CAST(:exclusive AS text[])");
            params.put("exclusive", f.exclusiveAny().toArray(String[]::new));
        }
        if (!f.sharedAny().isEmpty()) {
            clauses.add("reserved_resources && CAST(:shared AS text[])");
            params.put("shared", f.sharedAny().stream().map(r -> "shared:" + r).toArray(String[]::new));
        }
        if (f.parentTask() != null) {
            clauses.add("parent_task_id = :parentTask");
            params.put("parentTask", f.parentTask());
        }
        if (f.childTask() != null) {
            clauses.add("id IN (SELECT c.parent_task_id FROM xhandler.job c WHERE c.id = :childTask)");
            params.put("childTask", f.childTask());
        }
        if (f.q() != null) {
            // pulp's q expressions over the task filters; their parameters are named qN
            io.github.projectopenubl.xhandler.models.jpa.filters.Sql.Params qParams = new io.github.projectopenubl.xhandler.models.jpa.filters.Sql.Params();
            String expression = f.q().where(qParams, (k, v) -> taskTerm(k, v, qParams));
            // Longest names first, so :p1 doesn't rewrite part of :p10
            List<String> names = qParams.values().keySet().stream().sorted((a, b) -> b.length() - a.length()).toList();
            for (String name : names) {
                expression = expression.replace(":" + name, ":q" + name);
                params.put("q" + name, qParams.values().get(name));
            }
            clauses.add("(" + expression + ")");
        }
        if (f.createdResource() != null) {
            clauses.add("created_resources @> CAST(:created AS jsonb)");
            params.put("created", "[{\"href\": " + tools.jackson.databind.json.JsonMapper.builder().build().writeValueAsString(f.createdResource()) + "}]");
        }
        return String.join(" AND ", clauses);
    }

    /** pulp's TaskFilter terms inside a {@code q} expression. */
    private static String taskTerm(String key, String value, io.github.projectopenubl.xhandler.models.jpa.filters.Sql.Params p) {
        return switch (key) {
            case "state" -> "state = " + p.add(value);
            case "state__in" -> "state IN (" + p.addAll(io.github.projectopenubl.xhandler.models.jpa.filters.Filters.csv(value)) + ")";
            case "state__ne" -> "state <> " + p.add(value);
            case "name" -> "name = " + p.add(value);
            case "name__contains" -> "strpos(name, " + p.add(value) + ") > 0";
            case "name__in" -> "name IN (" + p.addAll(io.github.projectopenubl.xhandler.models.jpa.filters.Filters.csv(value)) + ")";
            case "name__ne" -> "name <> " + p.add(value);
            case "logging_cid" -> "correlation_id = " + p.add(value);
            case "logging_cid__contains" -> "strpos(correlation_id, " + p.add(value) + ") > 0";
            case "xh_id__in" -> io.github.projectopenubl.xhandler.models.jpa.filters.Filters.inIds("id",
                    io.github.projectopenubl.xhandler.models.jpa.filters.Filters.uuids(value, key), p);
            case "prn__in" -> io.github.projectopenubl.xhandler.models.jpa.filters.Filters.inIds("id",
                    io.github.projectopenubl.xhandler.models.jpa.filters.Filters.prns(value, "xhandler.task", key), p);
            case "xh_href__in" -> io.github.projectopenubl.xhandler.models.jpa.filters.Filters.inIds("id",
                    io.github.projectopenubl.xhandler.models.jpa.filters.Filters.hrefs(value, "xhandler.task", key), p);
            default -> throw io.github.projectopenubl.xhandler.resources.exceptions.ApiException.field("q", "El filtro '" + key + "' no existe.");
        };
    }

    @Override
    public java.util.Map<UUID, List<UUID>> getChildTasks(List<UUID> parents) {
        java.util.Map<UUID, List<UUID>> children = new java.util.HashMap<>();
        if (parents.isEmpty()) {
            return children;
        }
        @SuppressWarnings("unchecked")
        List<Object[]> rows = repository.getEntityManager()
                .createNativeQuery("SELECT parent_task_id, id FROM xhandler.job WHERE parent_task_id = ANY (CAST(:p AS uuid[])) ORDER BY created_at")
                .setParameter("p", parents.stream().map(UUID::toString).toArray(String[]::new))
                .getResultList();
        for (Object[] r : rows) {
            children.computeIfAbsent((UUID) r[0], k -> new java.util.ArrayList<>()).add((UUID) r[1]);
        }
        return children;
    }

    @Override
    public int purgeTasks(java.time.Instant before, List<String> states, List<UUID> ids) {
        var query = repository.getEntityManager()
                .createNativeQuery("DELETE FROM xhandler.job WHERE finished_at < :before AND state = ANY (CAST(:states AS text[]))"
                        + (ids == null ? "" : " AND id = ANY (CAST(:ids AS uuid[]))")
                        + " AND NOT EXISTS (SELECT 1 FROM xhandler.job c WHERE c.parent_task_id = job.id AND c.state IN ('waiting', 'running', 'canceling'))")
                .setParameter("before", before)
                .setParameter("states", states.toArray(String[]::new));
        if (ids != null) {
            query.setParameter("ids", ids.toArray(UUID[]::new));
        }
        return query.executeUpdate();
    }
}
