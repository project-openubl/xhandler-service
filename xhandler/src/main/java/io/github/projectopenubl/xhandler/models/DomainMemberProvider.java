package io.github.projectopenubl.xhandler.models;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

/** Storage of {@link DomainMemberModel}s; every method joins the caller's transaction, which entered the domain. */
public interface DomainMemberProvider {

    /** Creates a domainMember with {@code id}: {@code init} sets its fields before it is persisted. */
    /** A new, not yet persisted domainMember with {@code id}; see {@link #persist}. */
    DomainMemberModel newDomainMember(UUID id);

    void persist(DomainMemberModel domainMember);

    void delete(DomainMemberModel domainMember);

    DomainMemberModel addDomainMember(UUID id, Consumer<DomainMemberModel> init);

    Optional<DomainMemberModel> getDomainMember(UUID id);

    /** Same as {@link #getDomainMember}, locking the row until the transaction ends. */
    Optional<DomainMemberModel> getDomainMemberForUpdate(UUID id);

    /** Same as {@link #getDomainMember}, share-locking the row until the transaction ends. */
    Optional<DomainMemberModel> getDomainMemberForShare(UUID id);

    /** Re-reads the domainMember from the database (after native updates that bypass the session). */
    void refresh(DomainMemberModel domainMember);

    /** Writes pending changes now, so constraint violations surface here. */
    void flush();

    List<DomainMemberModel> getDomainMembers();

    long countDomainMembers(String role);
}
