package io.github.projectopenubl.xhandler.security;

import io.github.projectopenubl.xhandler.models.MembershipProvider;
import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import java.util.Set;
import java.util.UUID;

/**
 * Opens a domain for the current transaction: checks the caller's permission, then sets {@code
 * app.domain_id} so row-level security shows only that domain's rows (DESIGN.md §6, §10.8).
 *
 * <p>Call it first in every {@code @Transactional} method that touches domain data. The caller's
 * permissions on a domain come from the roles assigned to them or to their groups on that domain or
 * globally, as in pulpcore's RBAC. Unknown domains and domains where the caller has no permission
 * at all are both 404, so ids don't leak; holding some permissions but not the one needed is 403.
 *
 * <p>API paths name a domain by its {@code name} (as in pulpcore); {@link #idOf} resolves it to the
 * id that row-level security and every table use.
 */
@ApplicationScoped
public class DomainAccess {

    private final MembershipProvider membership;
    private final CurrentActor currentActor;
    private final DomainsConfig domains;

    public DomainAccess(MembershipProvider membership, CurrentActor currentActor, DomainsConfig domains) {
        this.membership = membership;
        this.currentActor = currentActor;
        this.domains = domains;
    }

    /**
     * The id of the live domain named {@code name}, through the SECURITY DEFINER {@code
     * xhandler.domain_id_by_name}: 404 if there is none. Permissions are checked by {@link #enter}.
     * While domains are disabled only the default domain resolves, as pulpcore's.
     */
    @Transactional
    public UUID idOf(String name) {
        if (name == null || name.isEmpty() || !domains.resolves(name)) {
            throw ApiException.notFound();
        }
        return membership.getDomainIdByName(name).orElseThrow(ApiException::notFound);
    }

    /** {@link #enter(UUID, Permission)} on the domain named {@code name} (a path parameter). */
    @Transactional(Transactional.TxType.MANDATORY)
    public DomainScope enter(String name, Permission permission) {
        return enter(idOf(name), permission);
    }

    @Transactional(Transactional.TxType.MANDATORY)
    public DomainScope enter(UUID domainId, Permission permission) {
        DomainScope scope = open(domainId);
        if (!scope.has(permission)) {
            throw ApiException.forbidden();
        }
        return scope;
    }

    /**
     * Opens the domain with whatever permissions the caller holds there (at least one): 404
     * otherwise. For reads that adapt to the caller, like {@code my_permissions}.
     */
    @Transactional(Transactional.TxType.MANDATORY)
    public DomainScope open(UUID domainId) {
        Actor actor = currentActor.get();
        Set<String> permissions = actor.userId() == null
                ? Set.of()
                : Permission.domainOnly(membership.getDomainPermissions(domainId, actor.userId()));
        if (permissions.isEmpty()) {
            throw ApiException.notFound();
        }
        setDomain(domainId);
        return new DomainScope(domainId, actor, permissions);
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
