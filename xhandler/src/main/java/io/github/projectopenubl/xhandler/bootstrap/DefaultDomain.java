package io.github.projectopenubl.xhandler.bootstrap;

import io.github.projectopenubl.xhandler.models.DomainModel;
import io.github.projectopenubl.xhandler.models.DomainProvider;
import io.github.projectopenubl.xhandler.models.MembershipProvider;
import io.github.projectopenubl.xhandler.security.DomainsConfig;
import io.github.projectopenubl.xhandler.utils.Ids;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Singleton;
import java.util.UUID;

/**
 * pulpcore's get_default_domain / _ensure_default_domain (util.py, apps.py): the domain named
 * {@code default} always exists, on the installation's storage (no storage of its own). Created
 * here if a database lacks it.
 */
@Singleton
public class DefaultDomain {

    private final MembershipProvider membership;
    private final DomainProvider domainProvider;

    public DefaultDomain(MembershipProvider membership, DomainProvider domainProvider) {
        this.membership = membership;
        this.domainProvider = domainProvider;
    }

    void onStart(@Observes StartupEvent event) {
        QuarkusTransaction.requiringNew().run(() -> {
            if (membership.getDomainIdByName(DomainsConfig.DEFAULT).isPresent()) {
                return;
            }
            UUID id = Ids.newId();
            membership.setDomain(id);
            DomainModel domain = domainProvider.newDomain(id);
            domain.setName(DomainsConfig.DEFAULT);
            domain.setDescription("Dominio predeterminado");
            domain.setCreatedBy("system");
            domainProvider.persist(domain);
        });
    }
}
