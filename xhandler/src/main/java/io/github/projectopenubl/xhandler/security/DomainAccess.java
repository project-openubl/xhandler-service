package io.github.projectopenubl.xhandler.security;

import io.github.projectopenubl.xhandler.models.MembershipProvider;
import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import java.util.UUID;

/**
 * Opens a domain for the current transaction: sets {@code app.domain_id} so row-level security shows
 * only that domain's rows (DESIGN.md §6, §10.8). Call it first in every {@code @Transactional} method
 * that touches domain data.
 *
 * <p>Who may do what is decided before the method runs, by its viewset's access policy (pulpcore's
 * RBAC, {@link io.github.projectopenubl.xhandler.security.policy.AccessPolicyFilter}); row-level
 * security stays underneath as a second wall. API paths name a domain by its {@code name}, as
 * pulpcore's; {@link #idOf} resolves it, and an unknown one is a 404 (pulp's DomainMiddleware).
 */
@ApplicationScoped
public class DomainAccess {

    private final MembershipProvider membership;
    private final CurrentActor currentActor;
    private final DomainsConfig domains;
    private final Rbac rbac;

    public DomainAccess(MembershipProvider membership, CurrentActor currentActor, DomainsConfig domains, Rbac rbac) {
        this.membership = membership;
        this.currentActor = currentActor;
        this.domains = domains;
        this.rbac = rbac;
    }

    /**
     * The id of the live domain named {@code name}, through the SECURITY DEFINER {@code
     * xhandler.domain_id_by_name}: 404 if there is none. While domains are disabled only the default
     * domain resolves, as pulpcore's.
     */
    @Transactional
    public UUID idOf(String name) {
        if (name == null || name.isEmpty() || !domains.resolves(name)) {
            throw ApiException.notFound();
        }
        return membership.getDomainIdByName(name).orElseThrow(ApiException::notFound);
    }

    /** {@link #enter(UUID)} on the domain named {@code name} (a path parameter). */
    @Transactional(Transactional.TxType.MANDATORY)
    public DomainScope enter(String name) {
        return enter(idOf(name));
    }

    /** Opens the domain for the caller, with the permissions they hold in it. */
    @Transactional(Transactional.TxType.MANDATORY)
    public DomainScope enter(UUID domainId) {
        Actor actor = currentActor.get();
        setDomain(domainId);
        return new DomainScope(domainId, actor, rbac.effectivePermissions(domainId));
    }

    /**
     * Opens a domain without a caller, for platform work (key rotation, schedules). Never reachable
     * from a request without an explicit platform check.
     */
    @Transactional(Transactional.TxType.MANDATORY)
    public DomainScope enterAsPlatform(UUID domainId) {
        setDomain(domainId);
        return DomainScope.platform(domainId, Actor.PLATFORM);
    }

    public void setDomain(UUID domainId) {
        membership.setDomain(domainId);
    }
}
