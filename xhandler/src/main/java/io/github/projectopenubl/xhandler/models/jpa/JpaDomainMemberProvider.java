package io.github.projectopenubl.xhandler.models.jpa;

import java.util.List;
import io.github.projectopenubl.xhandler.models.*;
import io.github.projectopenubl.xhandler.models.jpa.entities.DomainMemberEntity;
import io.github.projectopenubl.xhandler.models.jpa.repositories.DomainMemberRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.LockModeType;
import jakarta.transaction.Transactional;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

@ApplicationScoped
@Transactional(Transactional.TxType.MANDATORY)
public class JpaDomainMemberProvider implements DomainMemberProvider {

    private final DomainMemberRepository repository;

    public JpaDomainMemberProvider(DomainMemberRepository repository) {
        this.repository = repository;
    }

    @Override
    public DomainMemberModel newDomainMember(UUID id) {
        DomainMemberEntity entity = new DomainMemberEntity();
        entity.setId(id);
        return new DomainMemberAdapter(entity);
    }

    @Override
    public void persist(DomainMemberModel domainMember) {
        repository.persist(DomainMemberAdapter.toEntity(domainMember));
    }

    @Override
    public void delete(DomainMemberModel domainMember) {
        repository.delete(DomainMemberAdapter.toEntity(domainMember));
    }

    @Override
    public DomainMemberModel addDomainMember(UUID id, Consumer<DomainMemberModel> init) {
        DomainMemberEntity entity = new DomainMemberEntity();
        entity.setId(id);
        DomainMemberModel model = new DomainMemberAdapter(entity);
        init.accept(model);
        repository.persist(entity);
        return model;
    }

    @Override
    public Optional<DomainMemberModel> getDomainMember(UUID id) {
        return repository.findByIdOptional(id).map(DomainMemberAdapter::new);
    }

    @Override
    public Optional<DomainMemberModel> getDomainMemberForUpdate(UUID id) {
        return repository.findByIdOptional(id, LockModeType.PESSIMISTIC_WRITE).map(DomainMemberAdapter::new);
    }

    @Override
    public Optional<DomainMemberModel> getDomainMemberForShare(UUID id) {
        return repository.findByIdOptional(id, LockModeType.PESSIMISTIC_READ).map(DomainMemberAdapter::new);
    }

    @Override
    public void refresh(DomainMemberModel domainMember) {
        repository.getEntityManager().refresh(DomainMemberAdapter.toEntity(domainMember));
    }

    @Override
    public void flush() {
        repository.flush();
    }

    @Override
    public List<DomainMemberModel> getDomainMembers() {
        return wrap(repository.list("order by createdAt"));
    }

    @Override
    public long countDomainMembers(String role) {
        return repository.count("role = ?1", role);
    }

    private static List<DomainMemberModel> wrap(List<DomainMemberEntity> entities) {
        return entities.stream().map(e -> (DomainMemberModel) new DomainMemberAdapter(e)).toList();
    }
}
