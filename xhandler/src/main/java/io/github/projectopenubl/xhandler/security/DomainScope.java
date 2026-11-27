package io.github.projectopenubl.xhandler.security;

import java.util.UUID;

/** The domain a request works in, who is acting, and with which role. */
public record DomainScope(UUID domainId, Actor actor, Role role) {}
