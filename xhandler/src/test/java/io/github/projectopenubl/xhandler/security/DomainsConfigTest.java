package io.github.projectopenubl.xhandler.security;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * pulpcore's {@code DOMAIN_ENABLED}: with domains disabled only the default domain resolves
 * (DomainAccess, GET /domains). A plain unit test: a Quarkus test profile would restart the
 * app's Dev Services (Keycloak) under the rest of the suite.
 */
class DomainsConfigTest {

    private static DomainsConfig domains(boolean enabled) {
        return () -> enabled;
    }

    @Test
    void with_domains_enabled_every_domain_resolves() {
        assertTrue(domains(true).resolves("default"));
        assertTrue(domains(true).resolves("bodega"));
    }

    @Test
    void with_domains_disabled_only_the_default_one_resolves() {
        assertTrue(domains(false).resolves(DomainsConfig.DEFAULT));
        assertFalse(domains(false).resolves("bodega"));
    }
}
