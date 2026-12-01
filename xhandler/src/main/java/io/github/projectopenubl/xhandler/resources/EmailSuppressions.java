package io.github.projectopenubl.xhandler.resources;

import io.github.projectopenubl.xhandler.representations.idm.SuppressionRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.admin.EmailSuppressionRepresentation;
import jakarta.ws.rs.POST;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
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
@Path("/{domain}/api/v1/email-suppressions")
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
        access.enter(domainId);
        return emailProvider.getEmailSuppressions().stream().map(r -> new SuppressionRepresentation(r.address(), r.reason(), r.createdAt())).toList();
    }

    /** Bounce processing (§26.5): the platform's email provider reports hard bounces and complaints (superuser). */
    @APIResponse(responseCode = "201", description = "Correo suprimido.",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = SuppressionRepresentation.class)))
    @Operation(operationId = "createEmailSuppression", summary = "Suprime un correo del dominio (rebote o queja)")
    @POST
    @Transactional
    public Response create(@PathParam("domain") String domainName, EmailSuppressionRepresentation body) {
        UUID domainId = access.idOf(domainName);
        DomainScope scope = access.enter(domainId);
        String address = body == null ? null : body.address();
        if (address == null || !address.contains("@")) {
            throw ApiException.field("address", "Indique el correo.");
        }
        String reason = body.reason() == null ? "hard_bounce" : body.reason();
        emailProvider.suppressEmail(domainId, address, reason);
        auditor.record(scope, "email.suppressed", "email", null, Map.of("address", address, "reason", reason));
        return Response.status(201).entity(emailProvider.getEmailSuppressions().stream().filter(r -> r.address().equalsIgnoreCase(normalize(address)))
                .findFirst().map(r -> new SuppressionRepresentation(r.address(), r.reason(), r.createdAt()))
                .orElse(new SuppressionRepresentation(normalize(address), reason, null))).build();
    }

    @APIResponse(responseCode = "204", description = "Dirección quitada de la lista de supresión.")
    @Operation(operationId = "removeEmailSuppression")
    @DELETE
    @Path("/{address}")
    @Transactional
    public Response remove(@PathParam("domain") String domainName, @PathParam("address") String address) {
        UUID domainId = access.idOf(domainName);
        DomainScope scope = access.enter(domainId);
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
