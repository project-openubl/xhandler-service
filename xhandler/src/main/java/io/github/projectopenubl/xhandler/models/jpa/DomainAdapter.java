package io.github.projectopenubl.xhandler.models.jpa;

import io.github.projectopenubl.xhandler.models.ModelType;
import io.github.projectopenubl.xhandler.models.DomainModel;
import io.github.projectopenubl.xhandler.models.jpa.entities.DomainEntity;
import java.time.Instant;
import java.util.UUID;

public class DomainAdapter implements DomainModel, JpaModel<DomainEntity> {

    private final DomainEntity entity;

    public DomainAdapter(DomainEntity entity) {
        this.entity = entity;
    }

    public static DomainEntity toEntity(DomainModel model) {
        return ((DomainAdapter) model).getEntity();
    }

    @Override
    public DomainEntity getEntity() {
        return entity;
    }

    @Override
    public UUID getId() {
        return entity.getId();
    }

    @Override
    public ModelType getModelType() {
        return ModelType.DOMAIN;
    }

    @Override
    public String getName() {
        return entity.getName();
    }

    @Override
    public void setName(String name) {
        entity.setName(name);
    }

    @Override
    public String getDescription() {
        return entity.getDescription();
    }

    @Override
    public void setDescription(String description) {
        entity.setDescription(description);
    }

    @Override
    public String getStatus() {
        return entity.getStatus();
    }

    @Override
    public void setStatus(String status) {
        entity.setStatus(status);
    }

    @Override
    public String getCreatedBy() {
        return entity.getCreatedBy();
    }

    @Override
    public void setCreatedBy(String createdBy) {
        entity.setCreatedBy(createdBy);
    }

    @Override
    public boolean isSendingPaused() {
        return entity.isSendingPaused();
    }

    @Override
    public void setSendingPaused(boolean sendingPaused) {
        entity.setSendingPaused(sendingPaused);
    }

    @Override
    public String getNotificationEmail() {
        return entity.getNotificationEmail();
    }

    @Override
    public void setNotificationEmail(String notificationEmail) {
        entity.setNotificationEmail(notificationEmail);
    }

    @Override
    public Instant getCreatedAt() {
        return entity.getCreatedAt();
    }

    @Override
    public void setCreatedAt(Instant createdAt) {
        entity.setCreatedAt(createdAt);
    }

    @Override
    public Instant getUpdatedAt() {
        return entity.getUpdatedAt();
    }

    @Override
    public void setUpdatedAt(Instant updatedAt) {
        entity.setUpdatedAt(updatedAt);
    }

    @Override
    public Instant getDeletedAt() {
        return entity.getDeletedAt();
    }

    @Override
    public void setDeletedAt(Instant deletedAt) {
        entity.setDeletedAt(deletedAt);
    }

    @Override
    public java.util.Map<String, String> getLabels() {
        return entity.getLabels() == null ? java.util.Map.of() : entity.getLabels();
    }

    @Override
    public void setLabels(java.util.Map<String, String> labels) {
        entity.setLabels(new java.util.HashMap<>(labels));
    }

    @Override
    public boolean isRedirectToObjectStorage() {
        return entity.isRedirectToObjectStorage();
    }

    @Override
    public void setRedirectToObjectStorage(boolean redirectToObjectStorage) {
        entity.setRedirectToObjectStorage(redirectToObjectStorage);
    }
}
