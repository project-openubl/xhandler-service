package io.github.projectopenubl.xhandler.models.jpa;

import io.github.projectopenubl.xhandler.models.*;
import io.github.projectopenubl.xhandler.models.jpa.entities.DomainEntity;
import io.github.projectopenubl.xhandler.models.jpa.repositories.DomainRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.LockModeType;
import jakarta.transaction.Transactional;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

@ApplicationScoped
@Transactional(Transactional.TxType.MANDATORY)
public class JpaDomainProvider implements DomainProvider {

    private final DomainRepository repository;

    public JpaDomainProvider(DomainRepository repository) {
        this.repository = repository;
    }

    @Override
    public DomainModel newDomain(UUID id) {
        DomainEntity entity = new DomainEntity();
        entity.setId(id);
        return new DomainAdapter(entity);
    }

    @Override
    public void persist(DomainModel domain) {
        repository.persist(DomainAdapter.toEntity(domain));
    }

    @Override
    public void delete(DomainModel domain) {
        repository.delete(DomainAdapter.toEntity(domain));
    }

    @Override
    public DomainModel addDomain(UUID id, Consumer<DomainModel> init) {
        DomainEntity entity = new DomainEntity();
        entity.setId(id);
        DomainModel model = new DomainAdapter(entity);
        init.accept(model);
        repository.persist(entity);
        return model;
    }

    @Override
    public Optional<DomainModel> getDomain(UUID id) {
        return repository.findByIdOptional(id).map(DomainAdapter::new);
    }

    @Override
    public Optional<DomainModel> getDomainForUpdate(UUID id) {
        return repository.findByIdOptional(id, LockModeType.PESSIMISTIC_WRITE).map(DomainAdapter::new);
    }

    @Override
    public Optional<DomainModel> getDomainForShare(UUID id) {
        return repository.findByIdOptional(id, LockModeType.PESSIMISTIC_READ).map(DomainAdapter::new);
    }

    @Override
    public void flush() {
        repository.flush();
    }

    @Override
    public void refresh(DomainModel domain) {
        repository.getEntityManager().refresh(DomainAdapter.toEntity(domain));
    }
}
