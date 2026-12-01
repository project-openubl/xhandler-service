package io.github.projectopenubl.xhandler.models;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Who may do what in which domain, through the SECURITY DEFINER functions (they cross domains), and
 * opening a domain for row-level security (DESIGN.md §6). Every method joins the caller's transaction.
 */
public interface MembershipProvider {

    /** A domain the caller may see (pulp's domain list scoped by view_domain). */
    record VisibleDomain(UUID id, String name, String description, String status, java.util.Map<String, String> labels,
            java.time.Instant createdAt, java.time.Instant updatedAt) {}

    /** {@code set_config('app.domain_id', domainId, true)}: row-level security shows that domain until the transaction ends. */
    void setDomain(UUID domainId);

    /** The live domain named {@code name} ({@code xhandler.domain_id_by_name}); empty if none. */
    Optional<UUID> getDomainIdByName(String name);

    /** Every live domain ({@code all}), or those of {@code ids} ({@code xhandler.visible_domains}). */
    List<VisibleDomain> getVisibleDomains(boolean all, java.util.Collection<UUID> ids);
}
