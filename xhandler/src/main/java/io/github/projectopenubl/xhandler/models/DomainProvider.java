package io.github.projectopenubl.xhandler.models;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

/** Storage of {@link DomainModel}s; every method joins the caller's transaction, which entered the domain. */
public interface DomainProvider {

    /** A new, not yet persisted domain with {@code id}; see {@link #persist}. */
    DomainModel newDomain(UUID id);

    void persist(DomainModel domain);

    void delete(DomainModel domain);

    DomainModel addDomain(UUID id, Consumer<DomainModel> init);

    Optional<DomainModel> getDomain(UUID id);

    /** Same as {@link #getDomain}, locking the row until the transaction ends. */
    Optional<DomainModel> getDomainForUpdate(UUID id);

    /** Same as {@link #getDomain}, share-locking the row until the transaction ends. */
    Optional<DomainModel> getDomainForShare(UUID id);

    /** Writes pending changes now, so constraint violations (a taken name) surface here. */
    void flush();

    /** Re-reads the domain from the database (after native updates that bypass the session). */
    void refresh(DomainModel domain);
}
