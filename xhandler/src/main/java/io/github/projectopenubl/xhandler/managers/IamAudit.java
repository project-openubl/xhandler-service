package io.github.projectopenubl.xhandler.managers;

import io.github.projectopenubl.xhandler.security.CurrentActor;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.Map;
import org.jboss.logging.Logger;

/**
 * Audits changes to users, groups, roles and global role assignments (DESIGN.md §6, §16): they
 * belong to no domain, so they go to the platform audit logger ({@code xhandler.audit.platform}),
 * like the admin API's changes.
 */
@ApplicationScoped
public class IamAudit {

    private static final Logger LOG = Logger.getLogger("xhandler.audit.platform");

    private final CurrentActor currentActor;

    public IamAudit(CurrentActor currentActor) {
        this.currentActor = currentActor;
    }

    public void record(String action, String objectType, Object objectId, Map<String, Object> details) {
        String actor = currentActor.isAuthenticated() ? currentActor.get().auditName() : "platform:worker";
        LOG.infof("actor=%s action=%s object=%s:%s details=%s", actor, action, objectType, objectId, details == null ? Map.of() : details);
    }
}
