package io.github.projectopenubl.xhandler.resources;

import io.github.projectopenubl.xhandler.representations.idm.SenderDomainRequestRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.SenderDomainRepresentation;
import io.github.projectopenubl.xhandler.models.EmailProvider;
import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import io.github.projectopenubl.xhandler.utils.Ids;
import io.github.projectopenubl.xhandler.managers.AuditManager;
import io.github.projectopenubl.xhandler.security.Permission;
import io.github.projectopenubl.xhandler.security.DomainAccess;
import io.github.projectopenubl.xhandler.security.DomainScope;
import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.transaction.Transactional;
import jakarta.validation.Valid;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.core.Response;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Hashtable;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.naming.directory.Attribute;
import javax.naming.directory.InitialDirContext;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;

/**
 * A domain's own sender domain (DESIGN.md §26.5): proven with a DNS TXT record
 * {@code _xhandler.<domain> TXT "xhandler-verification=<token>"}. The DKIM and SPF records for the
 * platform's mail provider come with the provider setup; verification only proves the domain
 * belongs to the domain, so mail may be sent as it.
 */
@Path("/api/v1/domains/{domain}/sender-domains")
public class SenderDomainResource {



    private static final SecureRandom RANDOM = new SecureRandom();

    private final DomainAccess access;
    private final EmailProvider emailProvider;
    private final AuditManager auditor;

    public SenderDomainResource(DomainAccess access, EmailProvider emailProvider, AuditManager auditor) {
        this.access = access;
        this.emailProvider = emailProvider;
        this.auditor = auditor;
    }

    @APIResponse(responseCode = "201", description = "Dominio agregado (o el existente).",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = SenderDomainRepresentation.class)))
    @Operation(operationId = "addSenderDomain")
    @POST
    @Transactional
    public Response add(@PathParam("domain") String domainName, @Valid SenderDomainRequestRepresentation request) {
        UUID domainId = access.idOf(domainName);
        DomainScope scope = access.enter(domainId, Permission.CHANGE_SENDER_DOMAIN);
        byte[] raw = new byte[16];
        RANDOM.nextBytes(raw);
        String senderDomain = request.domain().toLowerCase(java.util.Locale.ROOT);
        UUID id = Ids.newId();
        emailProvider.addSenderDomain(id, domainId, senderDomain, HexFormat.of().formatHex(raw));
        auditor.record(scope, "sender_domain.added", "sender_domain", senderDomain);
        return Response.status(201).entity(find(senderDomain)).build();
    }

    @Operation(operationId = "listSenderDomains")
    @GET
    @Transactional
    public List<SenderDomainRepresentation> list(@PathParam("domain") String domainName) {
        UUID domainId = access.idOf(domainName);
        access.enter(domainId, Permission.VIEW_SENDER_DOMAIN);
        return emailProvider.getSenderDomains().stream().map(SenderDomainResource::view).toList();
    }

    @Operation(operationId = "verifySenderDomain")
    @POST
    @Path("/{senderDomain}/verify")
    public SenderDomainRepresentation verify(@PathParam("domain") String domainName, @PathParam("senderDomain") String senderDomain) {
        UUID domainId = access.idOf(domainName);
        SenderDomainRepresentation pending = QuarkusTransaction.requiringNew().call(() -> {
            access.enter(domainId, Permission.CHANGE_SENDER_DOMAIN);
            return find(senderDomain.toLowerCase(java.util.Locale.ROOT));
        });
        if (!txtRecords(pending.txtName()).contains(pending.txtValue())) {
            throw ApiException.conflict("dns_record_missing", "No se encontró el registro TXT " + pending.txtName() + " con el valor indicado.");
        }
        return QuarkusTransaction.requiringNew().call(() -> {
            DomainScope scope = access.enter(domainId, Permission.CHANGE_SENDER_DOMAIN);
            emailProvider.markSenderDomainVerified(pending.domain());
            auditor.record(scope, "sender_domain.verified", "sender_domain", pending.domain());
            return find(pending.domain());
        });
    }

    static List<String> txtRecords(String name) {
        try {
            Hashtable<String, String> env = new Hashtable<>(Map.of("java.naming.factory.initial", "com.sun.jndi.dns.DnsContextFactory",
                    "com.sun.jndi.dns.timeout.initial", "3000", "com.sun.jndi.dns.timeout.retries", "2"));
            Attribute txt = new InitialDirContext(env).getAttributes(name, new String[] {"TXT"}).get("TXT");
            if (txt == null) {
                return List.of();
            }
            List<String> values = new java.util.ArrayList<>();
            for (int i = 0; i < txt.size(); i++) {
                values.add(txt.get(i).toString().replace("\"", ""));
            }
            return values;
        } catch (javax.naming.NamingException e) {
            return List.of();
        }
    }

    private SenderDomainRepresentation find(String senderDomain) {
        return emailProvider.getSenderDomain(senderDomain).map(SenderDomainResource::view).orElseThrow(ApiException::notFound);
    }

    static SenderDomainRepresentation view(EmailProvider.SenderDomain r) {
        String senderDomain = r.domain();
        return new SenderDomainRepresentation(r.id(), senderDomain, "_xhandler." + senderDomain, "xhandler-verification=" + r.verificationToken(), r.verifiedAt());
    }
}
