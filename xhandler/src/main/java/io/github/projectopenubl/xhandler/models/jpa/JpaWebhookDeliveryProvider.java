package io.github.projectopenubl.xhandler.models.jpa;

import java.util.List;
import io.github.projectopenubl.xhandler.models.*;
import io.github.projectopenubl.xhandler.models.jpa.entities.WebhookDeliveryEntity;
import io.github.projectopenubl.xhandler.models.jpa.repositories.WebhookDeliveryRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.LockModeType;
import jakarta.transaction.Transactional;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

@ApplicationScoped
@Transactional(Transactional.TxType.MANDATORY)
public class JpaWebhookDeliveryProvider implements WebhookDeliveryProvider {

    private final WebhookDeliveryRepository repository;

    public JpaWebhookDeliveryProvider(WebhookDeliveryRepository repository) {
        this.repository = repository;
    }

    @Override
    public WebhookDeliveryModel newWebhookDelivery(UUID id) {
        WebhookDeliveryEntity entity = new WebhookDeliveryEntity();
        entity.setId(id);
        return new WebhookDeliveryAdapter(entity);
    }

    @Override
    public void persist(WebhookDeliveryModel webhookDelivery) {
        repository.persist(WebhookDeliveryAdapter.toEntity(webhookDelivery));
    }

    @Override
    public void delete(WebhookDeliveryModel webhookDelivery) {
        repository.delete(WebhookDeliveryAdapter.toEntity(webhookDelivery));
    }

    @Override
    public WebhookDeliveryModel addWebhookDelivery(UUID id, Consumer<WebhookDeliveryModel> init) {
        WebhookDeliveryEntity entity = new WebhookDeliveryEntity();
        entity.setId(id);
        WebhookDeliveryModel model = new WebhookDeliveryAdapter(entity);
        init.accept(model);
        repository.persist(entity);
        return model;
    }

    @Override
    public Optional<WebhookDeliveryModel> getWebhookDelivery(UUID id) {
        return repository.findByIdOptional(id).map(WebhookDeliveryAdapter::new);
    }

    @Override
    public Optional<WebhookDeliveryModel> getWebhookDeliveryForUpdate(UUID id) {
        return repository.findByIdOptional(id, LockModeType.PESSIMISTIC_WRITE).map(WebhookDeliveryAdapter::new);
    }

    @Override
    public Optional<WebhookDeliveryModel> getWebhookDeliveryForShare(UUID id) {
        return repository.findByIdOptional(id, LockModeType.PESSIMISTIC_READ).map(WebhookDeliveryAdapter::new);
    }

    @Override
    public void refresh(WebhookDeliveryModel webhookDelivery) {
        repository.getEntityManager().refresh(WebhookDeliveryAdapter.toEntity(webhookDelivery));
    }

    @Override
    public void flush() {
        repository.flush();
    }

    /** Deliveries' filterset: status, event type, timestamps. */
    static final io.github.projectopenubl.xhandler.models.jpa.filters.FilterSet DELIVERIES = io.github.projectopenubl.xhandler.models.jpa.filters.FilterSet.of("id", null)
            .exact("status", "status").exact("event_type", "event_type").datetime("delivered_at", "delivered_at")
            .timestamps("created_at", "updated_at").orderable("delivered_at", "delivered_at");

    @Override
    public List<WebhookDeliveryModel> getWebhookDeliveries(UUID subscriptionId, io.github.projectopenubl.xhandler.models.jpa.filters.ListQuery query, int offset, int limit) {
        io.github.projectopenubl.xhandler.models.jpa.filters.Sql.Params params = new io.github.projectopenubl.xhandler.models.jpa.filters.Sql.Params();
        List<UUID> ids = io.github.projectopenubl.xhandler.models.jpa.filters.ListSql.ids(repository.getEntityManager(), "xhandler.webhook_delivery", "subscription_id = " + params.add(subscriptionId),
                params, DELIVERIES, query, "-xh_created", "id DESC", offset, limit);
        if (ids.isEmpty()) {
            return List.of();
        }
        java.util.Map<UUID, WebhookDeliveryEntity> byId = new java.util.HashMap<>();
        repository.find("id in ?1", ids).list().forEach(e -> byId.put(e.getId(), e));
        return wrap(ids.stream().map(byId::get).filter(java.util.Objects::nonNull).toList());
    }

    @Override
    public long countWebhookDeliveries(UUID subscriptionId, io.github.projectopenubl.xhandler.models.jpa.filters.ListQuery query) {
        io.github.projectopenubl.xhandler.models.jpa.filters.Sql.Params params = new io.github.projectopenubl.xhandler.models.jpa.filters.Sql.Params();
        return io.github.projectopenubl.xhandler.models.jpa.filters.ListSql.count(repository.getEntityManager(), "xhandler.webhook_delivery", "subscription_id = " + params.add(subscriptionId),
                params, DELIVERIES, query);
    }

    private static List<WebhookDeliveryModel> wrap(List<WebhookDeliveryEntity> entities) {
        return entities.stream().map(e -> (WebhookDeliveryModel) new WebhookDeliveryAdapter(e)).toList();
    }
}
