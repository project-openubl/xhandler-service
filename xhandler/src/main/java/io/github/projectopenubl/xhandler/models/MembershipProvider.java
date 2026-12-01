package io.github.projectopenubl.xhandler.models;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Who may do what in which domain, through the SECURITY DEFINER functions (they cross domains), and
 * opening a domain for row-level security (DESIGN.md §6). Every method joins the caller's transaction.
 */
public interface MembershipProvider {

    /** A domain row of the list (pulp's DomainViewSet queryset). */
    record VisibleDomain(UUID id, String name, String description, java.util.Map<String, String> labels, boolean redirectToObjectStorage,
            java.time.Instant createdAt, java.time.Instant updatedAt) {}

    /**
     * pulp's DomainFilter on the domain list: the query parameters by name ({@code name},
     * {@code name__icontains}, {@code xh_label_select}, {@code xh_id__in}, {@code q}, …), the
     * ordering, and the scope ({@code all} domains or those in {@code ids}).
     */
    record DomainSearch(java.util.Map<String, String> filters, String ordering, boolean all, java.util.Collection<UUID> ids) {}

    /** {@code set_config('app.domain_id', domainId, true)}: row-level security shows that domain until the transaction ends. */
    void setDomain(UUID domainId);

    /** The live domain named {@code name} ({@code xhandler.domain_id_by_name}); empty if none. */
    Optional<UUID> getDomainIdByName(String name);

    /** A page of the domains a search selects. */
    List<VisibleDomain> searchDomains(DomainSearch search, int offset, int limit);

    long countDomains(DomainSearch search);

    /** A domain's name by its id, across domains; empty if there is none. */
    Optional<String> getDomainName(UUID id);
}
