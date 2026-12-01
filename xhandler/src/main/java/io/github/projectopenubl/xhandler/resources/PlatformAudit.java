package io.github.projectopenubl.xhandler.resources;

import org.jboss.logging.Logger;

/** The platform audit log category of the superuser-only platform endpoints. */
public final class PlatformAudit {

    public static final Logger LOG = Logger.getLogger("xhandler.audit.platform");

    private PlatformAudit() {}
}
