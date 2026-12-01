package io.github.projectopenubl.xhandler.resources;

import io.github.projectopenubl.xhandler.representations.idm.ConformityRepresentation;
import io.github.projectopenubl.xhandler.managers.CompanyManager;
import io.github.projectopenubl.xhandler.models.DocumentProvider;
import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import io.github.projectopenubl.xhandler.representations.idm.PageRepresentation;
import io.github.projectopenubl.xhandler.managers.AuditManager;
import io.github.projectopenubl.xhandler.models.DocumentModel;
import io.github.projectopenubl.xhandler.security.Permission;
import io.github.projectopenubl.xhandler.security.DomainAccess;
import io.github.projectopenubl.xhandler.security.DomainScope;
import io.github.projectopenubl.xhandler.models.ConformityProvider;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Response;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.enums.SchemaType;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;

/**
 * Factura negociable conformity (DESIGN.md §11.8): per document, per company, and an export for
 * factoring (no CAVALI integration). An objected factura gets a guided credit note type 13.
 */
@Path("/{domain}/api/v1")
public class ConformityResource {

    private final CompanyManager companyManager;

    private final DocumentProvider documentProvider;


    private final DomainAccess access;
    private final ConformityProvider conformityProvider;
    private final AuditManager auditor;

    public ConformityResource(DomainAccess access, ConformityProvider conformityProvider, AuditManager auditor, DocumentProvider documentProvider, CompanyManager companyManager) {
        this.companyManager = companyManager;
        this.documentProvider = documentProvider;
        this.access = access;
        this.conformityProvider = conformityProvider;
        this.auditor = auditor;
    }

    @Operation(operationId = "getDocumentConformity")
    @GET
    @Path("/documents/{documentId}/conformity")
    @Transactional
    public ConformityRepresentation document(@PathParam("domain") String domainName, @PathParam("documentId") UUID documentId) {
        UUID domainId = access.idOf(domainName);
        access.enter(domainId);
        ConformityProvider.ConformityRow r = conformityProvider.getDocumentConformity(documentId).orElseThrow(ApiException::notFound);
        Map<String, Object> creditNote = null;
        if ("objected".equals(r.state())) {
            creditNote = creditNote13(documentProvider.getDocument(documentId).orElse(null));
        }
        return view(r, creditNote);
    }

    @Operation(operationId = "listConformity", summary = "Facturas negociables de la empresa y su conformidad, las más recientes primero")
    @GET
    @Path("/companies/{companyId}/conformity")
    @Transactional
    public PageRepresentation<ConformityRepresentation> list(@PathParam("domain") String domainName, @PathParam("companyId") UUID companyId,
            @Schema(description = "pending, agreed, objected o silent_agreement; sin filtro, todas.") @QueryParam("state") String state,
            @QueryParam("xh_id__in") String xhIds, @QueryParam("q") String q, @QueryParam("ordering") String ordering,
            @QueryParam("limit") Integer limit, @QueryParam("offset") Integer offset) {
        UUID domainId = access.idOf(domainName);
        access.enter(domainId);
        companyManager.getCompany(companyId);
        int size = PageRepresentation.limit(limit);
        int start = PageRepresentation.offset(offset);
        var query = BaseFilters.with(BaseFilters.own("state", state), xhIds, null, null, q, ordering);
        return PageRepresentation.of(rows(companyId, state, query, size, start).stream().map(r -> view(r, null)).toList(),
                conformityProvider.countConformities(companyId, query), size, start);
    }

    /** For factoring: facturas negociables and their conformity, as CSV. */
    @APIResponse(responseCode = "200", description = "Facturas negociables y su conformidad (CSV).", content = {
            @Content(mediaType = "text/csv", schema = @Schema(type = SchemaType.STRING, format = "binary"))
    })
    @Operation(operationId = "exportConformity")
    @GET
    @Path("/companies/{companyId}/conformity/export")
    @Transactional
    public Response export(@PathParam("domain") String domainName, @PathParam("companyId") UUID companyId, @QueryParam("state") String state) {
        UUID domainId = access.idOf(domainName);
        DomainScope scope = access.enter(domainId);
        companyManager.getCompany(companyId);
        StringBuilder csv = new StringBuilder("﻿serie_numero,fecha_emision,adquirente_ruc,adquirente,moneda,total,conformidad,"
                + "aceptada_sunat,vence_plazo,resuelta\r\n");
        for (ConformityProvider.ConformityRow r : rows(companyId, state, BaseFilters.with(BaseFilters.own("state", state), null, null, null, null, null), EXPORT_LIMIT, 0)) {
            csv.append(String.join(",", List.of(r.serie() + "-" + r.numero(), String.valueOf(r.fechaEmision()), nz(r.buyerRuc()),
                    quote(nz(r.customerNombre())), nz(r.moneda()), nz(r.total()), r.state(), String.valueOf(r.acceptedAt()),
                    String.valueOf(r.windowEndsAt()), r.resolvedAt() == null ? "" : String.valueOf(r.resolvedAt())))).append("\r\n");
        }
        auditor.record(scope, "conformity.exported", "company", companyId, Map.of("state", state == null ? "all" : state));
        return Response.ok(csv.toString().getBytes(StandardCharsets.UTF_8)).type("text/csv; charset=utf-8")
                .header("Content-Disposition", "attachment; filename=\"facturas-negociables-" + companyId + ".csv\"").build();
    }

    /** Rows in one CSV export: the most recent ones. */
    private static final int EXPORT_LIMIT = 1000;

    private List<ConformityProvider.ConformityRow> rows(UUID companyId, String state,
            io.github.projectopenubl.xhandler.models.jpa.filters.ListQuery query, int limit, int offset) {
        if (state != null && !List.of("pending", "agreed", "objected", "silent_agreement").contains(state)) {
            throw ApiException.invalid("invalid_request", "state debe ser pending, agreed, objected o silent_agreement.", null);
        }
        return conformityProvider.getConformities(companyId, query, limit, offset);
    }

    /**
     * The guided correction after an objection: a credit note type 13 (ajustes de montos y/o fechas
     * de pago) on the factura, to complete with the corrected cuotas and send to {@code POST /documents}.
     */
    static Map<String, Object> creditNote13(DocumentModel d) {
        Map<String, Object> cliente = new LinkedHashMap<>();
        cliente.put("tipo_documento_identidad", d.getCustomerTipo());
        cliente.put("numero_documento_identidad", d.getCustomerNumero());
        cliente.put("nombre", d.getCustomerNombre());
        Map<String, Object> spec = new LinkedHashMap<>();
        spec.put("tipo_nota", "13");
        spec.put("comprobante_afectado_tipo", "01");
        spec.put("comprobante_afectado_serie_numero", d.serieNumero());
        spec.put("descripcion_sustento", "Ajuste del monto neto pendiente de pago y/o de las fechas de vencimiento");
        spec.put("moneda", d.getMoneda());
        spec.put("cliente", cliente);
        spec.put("forma_pago", Map.of("tipo", "Credito", "cuotas", List.of()));
        spec.put("detalles", List.of());
        return Map.of("kind", "CreditNote", "spec", spec);
    }

    private static ConformityRepresentation view(ConformityProvider.ConformityRow r, Map<String, Object> creditNote) {
        return new ConformityRepresentation(r.documentId(), r.serie() + "-" + r.numero(), r.buyerRuc(), r.state(), r.acceptedAt(),
                r.windowEndsAt(), r.checkedAt(), r.checkDetail(), r.resolvedAt(), creditNote);
    }

    private static String nz(Object value) {
        return value == null ? "" : value.toString();
    }

    private static String quote(String value) {
        String v = !value.isEmpty() && "=+-@\t\r".indexOf(value.charAt(0)) >= 0 ? "'" + value : value;
        return "\"" + v.replace("\"", "\"\"") + "\"";
    }
}
