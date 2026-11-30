package io.github.projectopenubl.xhandler.security;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

/**
 * Domains, as pulpcore's {@code DOMAIN_ENABLED} (DESIGN.md §6): off by default, so an
 * installation is single-tenant and everything lives in the {@link #DEFAULT} domain, which always
 * exists; multi-tenant deployments set {@code XHANDLER_DOMAINS_ENABLED=true}. The API's paths
 * keep the domain in both modes.
 */
@ConfigMapping(prefix = "xhandler.domains")
public interface DomainsConfig {

    /** The domain every installation has (V3 migration): it can't be renamed or deleted. */
    String DEFAULT = "default";

    @WithDefault("false")
    boolean enabled();

    /** Whether a domain of this name may be reached: any with domains enabled, else only the default. */
    default boolean resolves(String name) {
        return enabled() || DEFAULT.equals(name);
    }
}
