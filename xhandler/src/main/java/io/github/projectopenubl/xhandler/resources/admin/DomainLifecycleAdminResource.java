package io.github.projectopenubl.xhandler.resources.admin;

import io.github.projectopenubl.xhandler.models.PrivacyProvider;
import io.github.projectopenubl.xhandler.representations.idm.admin.ArchivePlanRequestRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.admin.AuditHoldRequestRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.admin.DomainArchivePlanRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.admin.DomainAuditHoldRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.admin.DomainStatusRepresentation;
import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import io.github.projectopenubl.xhandler.security.PlatformAdmin;
import io.github.projectopenubl.xhandler.security.DomainAccess;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.extensions.Extension;

/**
 * Domain lifecycle for platform admins (DESIGN.md §13): tax-audit holds, the archive plan and
 * cancelling an exit within its period.
 */
@Extension(name = AdminOpenApi.PROFILE_EXTENSION, value = "")
@Path("/api/admin/v1/data-protection/domains/{domain}")
public class DomainLifecycleAdminResource {

    private final PlatformAdmin admin;
    private final PrivacyProvider privacy;
    private final DomainAccess access;

    public DomainLifecycleAdminResource(PlatformAdmin admin, PrivacyProvider privacy, DomainAccess access) {
        this.admin = admin;
        this.privacy = privacy;
        this.access = access;
    }

    /** A tax audit: nothing of the domain is deleted while it holds (retention, exit). */
    @Operation(operationId = "adminSetDomainAuditHold", summary = "Activa o quita la retención por fiscalización de un dominio")
    @PUT
    @Path("/audit-hold")
    @Transactional
    public DomainAuditHoldRepresentation auditHold(@PathParam("domain") String domainName, AuditHoldRequestRepresentation body) {
        UUID domainId = domainIdOf(domainName);
        String who = admin.require();
        access.enterAsPlatform(domainId);
        boolean hold = body != null && Boolean.TRUE.equals(body.auditHold());
        found(privacy.setAuditHold(domainId, hold));
        AdminLog.PLATFORM_AUDIT.infof("admin %s set audit_hold=%s on domain %s", who, hold, domainId);
        return new DomainAuditHoldRepresentation(domainId, hold);
    }

    @Operation(operationId = "adminSetDomainArchivePlan", summary = "Activa o quita el plan de archivo de un dominio")
    @PUT
    @Path("/archive-plan")
    @Transactional
    public DomainArchivePlanRepresentation archivePlan(@PathParam("domain") String domainName, ArchivePlanRequestRepresentation body) {
        UUID domainId = domainIdOf(domainName);
        String who = admin.require();
        access.enterAsPlatform(domainId);
        boolean archive = body != null && Boolean.TRUE.equals(body.archivePlan());
        found(privacy.setArchivePlan(domainId, archive));
        if (!archive) {
            // An exited domain that drops the archive plan gets its deletion date (the 2-year limit)
            privacy.scheduleExitedDomainDeletion(domainId);
        }
        AdminLog.PLATFORM_AUDIT.infof("admin %s set archive_plan=%s on domain %s", who, archive, domainId);
        return new DomainArchivePlanRepresentation(domainId, archive);
    }

    /** The domain comes back before its data is deleted. */
    @Operation(operationId = "adminCancelDomainExit", summary = "Cancela la salida de un dominio antes de que se borren sus datos")
    @POST
    @Path("/exit/cancel")
    @Transactional
    public DomainStatusRepresentation cancelExit(@PathParam("domain") String domainName) {
        UUID domainId = domainIdOf(domainName);
        String who = admin.require();
        access.enterAsPlatform(domainId);
        int changed = privacy.cancelExit(domainId);
        if (changed == 0) {
            throw ApiException.notFound();
        }
        AdminLog.PLATFORM_AUDIT.infof("admin %s cancelled the exit of domain %s", who, domainId);
        return new DomainStatusRepresentation(domainId, "active");
    }

    /** 404 when the update changed no row (unknown or deleted domain). */
    private static void found(int changed) {
        if (changed == 0) {
            throw ApiException.notFound();
        }
    }

    /** The id of the named domain, after the platform check, so names don't leak to non-admins. */
    private UUID domainIdOf(String name) {
        admin.require();
        return access.idOf(name);
    }
}
