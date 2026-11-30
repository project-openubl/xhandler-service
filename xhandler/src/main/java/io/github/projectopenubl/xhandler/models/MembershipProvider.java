package io.github.projectopenubl.xhandler.models;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Who may do what in which domain, through the SECURITY DEFINER functions (they cross domains), and
 * opening a domain for row-level security (DESIGN.md §6). Every method joins the caller's transaction.
 */
public interface MembershipProvider {

    /** A domain where the user holds an assignment, with their permission codenames there. */
    record MemberDomain(UUID id, String name, String description, String status, java.util.Map<String, String> labels,
            java.time.Instant createdAt, java.time.Instant updatedAt, List<String> permissions) {}

    /** The user's permission codenames on the domain ({@code xhandler.domain_permissions}); empty if none. */
    List<String> getDomainPermissions(UUID domainId, UUID userId);


    /** {@code set_config('app.domain_id', domainId, true)}: row-level security shows that domain until the transaction ends. */
    void setDomain(UUID domainId);

    /** The live domain named {@code name} ({@code xhandler.domain_id_by_name}); empty if none. */
    Optional<UUID> getDomainIdByName(String name);

    /** The domains of the user ({@code xhandler.domains_of}). */
    List<MemberDomain> getDomainsOf(UUID userId);
}
