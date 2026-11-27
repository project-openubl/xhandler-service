package io.github.projectopenubl.xhandler.models;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Who belongs to which domain, through the SECURITY DEFINER functions (they cross domains), and
 * opening a domain for row-level security (DESIGN.md §6). Every method joins the caller's transaction.
 */
public interface MembershipProvider {

    /** A domain the caller belongs to, with the caller's role in it. */
    record MemberDomain(UUID id, String name, String description, String role) {}

    /** The caller's role in the domain as a member ({@code xhandler.member_role}); empty if none. */
    Optional<String> getMemberRole(UUID domainId, String kind, String subject);


    /** {@code set_config('app.domain_id', domainId, true)}: row-level security shows that domain until the transaction ends. */
    void setDomain(UUID domainId);

    /** The live domain named {@code name} ({@code xhandler.domain_id_by_name}); empty if none. */
    Optional<UUID> getDomainIdByName(String name);

    /** The domains of the caller ({@code xhandler.domains_of}). */
    List<MemberDomain> getDomainsOf(String kind, String subject);
}
