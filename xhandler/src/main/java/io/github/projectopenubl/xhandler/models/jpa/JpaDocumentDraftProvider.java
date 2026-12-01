package io.github.projectopenubl.xhandler.models.jpa;

import java.util.Map;
import java.util.List;
import java.util.HashMap;
import io.github.projectopenubl.xhandler.models.*;
import io.github.projectopenubl.xhandler.models.jpa.entities.DocumentDraftEntity;
import io.github.projectopenubl.xhandler.models.jpa.repositories.DocumentDraftRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.LockModeType;
import jakarta.transaction.Transactional;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

@ApplicationScoped
@Transactional(Transactional.TxType.MANDATORY)
public class JpaDocumentDraftProvider implements DocumentDraftProvider {

    private final DocumentDraftRepository repository;

    public JpaDocumentDraftProvider(DocumentDraftRepository repository) {
        this.repository = repository;
    }

    @Override
    public DocumentDraftModel newDocumentDraft(UUID id) {
        DocumentDraftEntity entity = new DocumentDraftEntity();
        entity.setId(id);
        return new DocumentDraftAdapter(entity);
    }

    @Override
    public void persist(DocumentDraftModel documentDraft) {
        repository.persist(DocumentDraftAdapter.toEntity(documentDraft));
    }

    @Override
    public void delete(DocumentDraftModel documentDraft) {
        repository.delete(DocumentDraftAdapter.toEntity(documentDraft));
    }

    @Override
    public DocumentDraftModel addDocumentDraft(UUID id, Consumer<DocumentDraftModel> init) {
        DocumentDraftEntity entity = new DocumentDraftEntity();
        entity.setId(id);
        DocumentDraftModel model = new DocumentDraftAdapter(entity);
        init.accept(model);
        repository.persist(entity);
        return model;
    }

    @Override
    public Optional<DocumentDraftModel> getDocumentDraft(UUID id) {
        return repository.findByIdOptional(id).map(DocumentDraftAdapter::new);
    }

    @Override
    public Optional<DocumentDraftModel> getDocumentDraftForUpdate(UUID id) {
        return repository.findByIdOptional(id, LockModeType.PESSIMISTIC_WRITE).map(DocumentDraftAdapter::new);
    }

    @Override
    public Optional<DocumentDraftModel> getDocumentDraftForShare(UUID id) {
        return repository.findByIdOptional(id, LockModeType.PESSIMISTIC_READ).map(DocumentDraftAdapter::new);
    }

    @Override
    public void refresh(DocumentDraftModel documentDraft) {
        repository.getEntityManager().refresh(DocumentDraftAdapter.toEntity(documentDraft));
    }

    @Override
    public void flush() {
        repository.flush();
    }

    /** The drafts' filterset (pulp style): company, status, kind, tipo, serie, timestamps. */
    static final io.github.projectopenubl.xhandler.models.jpa.filters.FilterSet DRAFTS =
            io.github.projectopenubl.xhandler.models.jpa.filters.FilterSet.of("id", null)
                    .uuid("company_id", "company_id").exact("status", "status").exact("kind", "kind")
                    .exact("tipo_comprobante", "tipo_comprobante").text("serie", "serie")
                    .timestamps("created_at", "updated_at").orderable("serie", "serie").orderable("status", "status");

    @Override
    public List<DocumentDraftModel> searchDrafts(io.github.projectopenubl.xhandler.models.jpa.filters.ListQuery query, int offset, int limit) {
        List<UUID> ids = io.github.projectopenubl.xhandler.models.jpa.filters.ListSql.ids(repository.getEntityManager(), "xhandler.document_draft",
                "deleted_at IS NULL", new io.github.projectopenubl.xhandler.models.jpa.filters.Sql.Params(), DRAFTS, query, "-xh_created", "id DESC",
                offset, limit);
        if (ids.isEmpty()) {
            return List.of();
        }
        Map<UUID, DocumentDraftEntity> byId = new HashMap<>();
        repository.find("id in ?1", ids).list().forEach(e -> byId.put(e.getId(), e));
        return ids.stream().map(byId::get).filter(java.util.Objects::nonNull).map(e -> (DocumentDraftModel) new DocumentDraftAdapter(e)).toList();
    }

    @Override
    public long countDrafts(io.github.projectopenubl.xhandler.models.jpa.filters.ListQuery query) {
        return io.github.projectopenubl.xhandler.models.jpa.filters.ListSql.count(repository.getEntityManager(), "xhandler.document_draft",
                "deleted_at IS NULL", new io.github.projectopenubl.xhandler.models.jpa.filters.Sql.Params(), DRAFTS, query);
    }

    private static List<DocumentDraftModel> wrap(List<DocumentDraftEntity> entities) {
        return entities.stream().map(e -> (DocumentDraftModel) new DocumentDraftAdapter(e)).toList();
    }
}
