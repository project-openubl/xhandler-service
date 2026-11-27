package io.github.projectopenubl.xhandler.models.jpa;

import io.github.projectopenubl.xhandler.models.ModelType;
import io.github.projectopenubl.xhandler.models.DomainMemberModel;
import io.github.projectopenubl.xhandler.models.jpa.entities.DomainMemberEntity;
import java.time.Instant;
import java.util.UUID;

public class DomainMemberAdapter implements DomainMemberModel, JpaModel<DomainMemberEntity> {

    private final DomainMemberEntity entity;

    public DomainMemberAdapter(DomainMemberEntity entity) {
        this.entity = entity;
    }

    public static DomainMemberEntity toEntity(DomainMemberModel model) {
        return ((DomainMemberAdapter) model).getEntity();
    }

    @Override
    public DomainMemberEntity getEntity() {
        return entity;
    }

    @Override
    public UUID getId() {
        return entity.getId();
    }

    @Override
    public ModelType getModelType() {
        return ModelType.DOMAIN_MEMBER;
    }

    @Override
    public UUID getDomainId() {
        return entity.getDomainId();
    }

    @Override
    public void setDomainId(UUID domainId) {
        entity.setDomainId(domainId);
    }

    @Override
    public String getKind() {
        return entity.getKind();
    }

    @Override
    public void setKind(String kind) {
        entity.setKind(kind);
    }

    @Override
    public String getSubject() {
        return entity.getSubject();
    }

    @Override
    public void setSubject(String subject) {
        entity.setSubject(subject);
    }

    @Override
    public String getRole() {
        return entity.getRole();
    }

    @Override
    public void setRole(String role) {
        entity.setRole(role);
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
}
