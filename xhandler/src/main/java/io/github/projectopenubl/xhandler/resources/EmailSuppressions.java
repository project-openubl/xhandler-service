package io.github.projectopenubl.xhandler.resources;

import io.github.projectopenubl.xhandler.representations.idm.SuppressionRepresentation;
import io.github.projectopenubl.xhandler.models.EmailProvider;
import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import io.github.projectopenubl.xhandler.managers.AuditManager;
import io.github.projectopenubl.xhandler.security.Permission;
import io.github.projectopenubl.xhandler.security.DomainAccess;
import io.github.projectopenubl.xhandler.security.DomainScope;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.core.Response;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;

/**
 * Addresses a domain no longer emails (DESIGN.md §26.5): hard bounces and complaints, recorded by
 * the platform's bounce processing; the domain sees them and may remove one after fixing it.
 */
@Path("/api/v1/domains/{domain}/email-suppressions")
public class EmailSuppressions {


    private final DomainAccess access;
    private final EmailProvider emailProvider;
    private final AuditManager auditor;

    public EmailSuppressions(DomainAccess access, EmailProvider emailProvider, AuditManager auditor) {
        this.access = access;
        this.emailProvider = emailProvider;
        this.auditor = auditor;
    }

    @Operation(operationId = "listEmailSuppressions")
    @GET
    @Transactional
    public List<SuppressionRepresentation> list(@PathParam("domain") String domainName) {
        UUID domainId = access.idOf(domainName);
        access.enter(domainId, Permission.VIEW_EMAIL_SUPPRESSION);
        return emailProvider.getEmailSuppressions().stream().map(r -> new SuppressionRepresentation(r.address(), r.reason(), r.createdAt())).toList();
    }

    @APIResponse(responseCode = "204", description = "Dirección quitada de la lista de supresión.")
    @Operation(operationId = "removeEmailSuppression")
    @DELETE
    @Path("/{address}")
    @Transactional
    public Response remove(@PathParam("domain") String domainName, @PathParam("address") String address) {
        UUID domainId = access.idOf(domainName);
        DomainScope scope = access.enter(domainId, Permission.CHANGE_EMAIL_SUPPRESSION);
        if (!emailProvider.deleteEmailSuppression(address)) {
            throw ApiException.notFound();
        }
        auditor.record(scope, "email.suppression_removed", "email", null, Map.of("address", normalize(address)));
        return Response.noContent().build();
    }


    static String normalize(String address) {
        return address.strip().toLowerCase(Locale.ROOT);
    }
}
