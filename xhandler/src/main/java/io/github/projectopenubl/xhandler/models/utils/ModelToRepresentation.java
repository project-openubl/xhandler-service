package io.github.projectopenubl.xhandler.models.utils;

import io.github.projectopenubl.xhandler.representations.idm.TaskRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.TaskErrorRepresentation;
import io.github.projectopenubl.xhandler.resources.ApiPaths;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import io.github.projectopenubl.xhandler.models.CompanyModel;
import io.github.projectopenubl.xhandler.models.DocumentDraftModel;
import io.github.projectopenubl.xhandler.models.DocumentModel;
import io.github.projectopenubl.xhandler.models.JobModel;
import io.github.projectopenubl.xhandler.models.SeriesModel;
import io.github.projectopenubl.xhandler.models.SigningKeyModel;
import io.github.projectopenubl.xhandler.models.DomainModel;
import io.github.projectopenubl.xhandler.models.WebhookDeliveryModel;
import io.github.projectopenubl.xhandler.models.WebhookSubscriptionModel;
import io.github.projectopenubl.xhandler.representations.idm.CertificateRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.CompanyRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.DeliveryRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.DocumentRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.DocumentStateRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.DraftRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.SeriesRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.DomainRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.WebhookRepresentation;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Models as the API returns them. */
@ApplicationScoped
public class ModelToRepresentation {

    private final ObjectMapper json;
    private final io.github.projectopenubl.xhandler.models.MembershipProvider membership;

    public ModelToRepresentation(ObjectMapper json, io.github.projectopenubl.xhandler.models.MembershipProvider membership) {
        this.json = json;
        this.membership = membership;
    }

    /** A company's href, under its domain (looked up by id: the domain can be renamed). */
    public String companyHref(UUID domainId, UUID companyId) {
        return ApiPaths.companyHref(membership.getDomainName(domainId).orElse(io.github.projectopenubl.xhandler.security.DomainsConfig.DEFAULT), companyId);
    }

    public CompanyRepresentation toRepresentation(CompanyModel c) {
        return new CompanyRepresentation(companyHref(c.getDomainId(), c.getId()), io.github.projectopenubl.xhandler.utils.Prn.company(c.getId()),
                c.getCreatedAt(), c.getUpdatedAt(), c.getId(), c.getRuc(), c.getRazonSocial(), c.getNombreComercial(), c.getSunatEnv(), c.getEmissionMode(),
                c.getRucVerifiedAt(), c.getEmail(), c.isDeliveredOnEmitDefault(), c.getDireccion(), c.getPdfFormat(),
                c.isEmailOnAccept(), c.getLogoRef() != null, c.getLibroReclamacionesUrl(), c.isActive(), c.getEmailSubject(),
                c.getEmailBody());
    }

    public SeriesRepresentation toRepresentation(SeriesModel s) {
        return new SeriesRepresentation(s.getId(), s.getSunatEnv(), s.getTipoComprobante(), s.getSerie(), s.getNextNumber(), s.isDefault(),
                s.isActive());
    }

    /** The company's certificate; {@code matchesRuc} when it was issued to the company's RUC. */
    public CertificateRepresentation toRepresentation(SigningKeyModel k, CompanyModel company) {
        return new CertificateRepresentation(k.getSubject(), k.getIssuer(), k.getSerial(), k.getRuc(), k.getValidFrom(), k.getValidUntil(),
                company.getRuc().equals(k.getRuc()));
    }

    public DomainRepresentation toRepresentation(DomainModel domain,
            io.github.projectopenubl.xhandler.managers.DomainStorageManager.View storage) {
        return new DomainRepresentation(domainHref(domain.getId()), domainPrn(domain.getId()), domain.getCreatedAt(), domain.getUpdatedAt(),
                domain.getName(), domain.getDescription(), domain.getLabels(), storage.storageClass(), storage.settings(),
                storage.redirectToObjectStorage());
    }

    public DomainRepresentation toRepresentation(io.github.projectopenubl.xhandler.models.MembershipProvider.VisibleDomain domain,
            io.github.projectopenubl.xhandler.managers.DomainStorageManager.View storage) {
        return new DomainRepresentation(domainHref(domain.id()), domainPrn(domain.id()), domain.createdAt(), domain.updatedAt(),
                domain.name(), domain.description(), domain.labels(), storage.storageClass(), storage.settings(),
                storage.redirectToObjectStorage());
    }

    /** The domain's PRN, {@code prn:xhandler.domain:<uuid>} (pulpcore's get_prn). */
    public static String domainPrn(UUID id) {
        return io.github.projectopenubl.xhandler.utils.Prn.domain(id);
    }

    /** The domain's path in the API (pulpcore's pulp_href: by pk, under the default domain). */
    public static String domainHref(UUID id) {
        return io.github.projectopenubl.xhandler.resources.ApiPaths.domainHref(id);
    }

    /** A task in {@code domain} (its domain's name), with the ids of the tasks it dispatched. */
    public TaskRepresentation toRepresentation(JobModel j, String domain, List<UUID> children) {
        List<Map<String, String>> created = j.getCreatedResources() == null ? List.of() : j.getCreatedResources();
        return new TaskRepresentation(ApiPaths.taskHref(domain, j.getId()), io.github.projectopenubl.xhandler.utils.Prn.task(j.getId()),
                j.getCreatedAt(), j.getUpdatedAt(), j.getState(), j.getName(), j.getCorrelationId(),
                j.getCreatedBy() == null ? null : ApiPaths.userHref(j.getCreatedBy()), j.getUnblockedAt(), j.getStartedAt(), j.getFinishedAt(),
                taskError(j.getError()), null, j.getParentTaskId() == null ? null : ApiPaths.taskHref(domain, j.getParentTaskId()),
                children.stream().map(c -> ApiPaths.taskHref(domain, c)).toList(),
                created.stream().map(c -> c.get("href")).toList(), created.stream().map(c -> c.get("prn")).toList(),
                List.of(j.getReservedResources()), j.getResult(), ApiPaths.domainHref(j.getDomainId()));
    }

    /** The task's error as pulpcore shows it; rows written before tasks carried {@code {kind, message}}. */
    static TaskErrorRepresentation taskError(Map<String, Object> error) {
        if (error == null) {
            return null;
        }
        Object description = error.containsKey("description") ? error.get("description") : error.get("message");
        return new TaskErrorRepresentation(description == null ? null : String.valueOf(description),
                error.get("traceback") == null ? null : String.valueOf(error.get("traceback")),
                error.get("error_code") == null ? null : String.valueOf(error.get("error_code")));
    }

    /** {@code secret} is shown once, when the subscription is created; null otherwise. */
    public WebhookRepresentation toRepresentation(WebhookSubscriptionModel s, String secret) {
        return new WebhookRepresentation(s.getId(), s.getUrl(), List.of(s.getEvents()), s.isActive(), s.getCreatedAt(), secret);
    }

    public DeliveryRepresentation toRepresentation(WebhookDeliveryModel d) {
        return new DeliveryRepresentation(d.getId(), d.getEventId(), d.getEventType(), d.getStatus(), d.getAttempts(), d.getNextAttemptAt(),
                d.getLastStatusCode(), d.getLastError(), d.getDeliveredAt(), d.getCreatedAt());
    }

    public DraftRepresentation toRepresentation(DocumentDraftModel d) {
        JsonNode spec = json.valueToTree(d.getSpec());
        JsonNode cliente = spec.path("cliente");
        DocumentRepresentation.Customer customer = cliente.isObject()
                ? new DocumentRepresentation.Customer(text(cliente, "tipo_documento_identidad"), text(cliente, "numero_documento_identidad"),
                        text(cliente, "nombre"))
                : null;
        return new DraftRepresentation(d.getId(), "xh:draft:" + d.getId(), d.getCompanyId(), d.getStatus(), d.getVersion(), d.getKind(),
                d.getTipoComprobante(), d.getSerie(), spec, d.getLabels(), customer, text(spec, "moneda"), d.getDocumentId(), d.getCreatedBy(),
                d.getCreatedAt(), d.getUpdatedAt());
    }

    public DocumentRepresentation toRepresentation(DocumentModel d) {
        return toRepresentation(d, null, null);
    }

    /** With the buyer's access link and the QR text, when the caller has them. */
    public DocumentRepresentation toRepresentation(DocumentModel d, String accessUrl, String qr) {
        return new DocumentRepresentation(d.getId(), "xh:document:" + d.getId(), d.getCompanyId(), d.getSunatEnv(), d.getKind(),
                d.getTipoComprobante(), d.getSerie(), d.getNumero(), d.serieNumero(), d.getFechaEmision(), d.getDeadlineAt(), d.getStatus(),
                d.getHoldReason(), d.getSunatCode(), d.getSunatDescription(), d.getSunatNotes(), d.getCodeClass(), d.getDigestValue(),
                d.getMoneda(), d.getTotal(),
                d.getCustomerNumero() == null ? null : new DocumentRepresentation.Customer(d.getCustomerTipo(), d.getCustomerNumero(),
                        d.getCustomerNombre()),
                d.getLabels(), d.getDeliveredAt(), d.getDeliveredSource(), d.getAttempts(), d.getNextAttemptAt(), d.getFirstSentAt(),
                d.getCdrReceivedAt(), d.getAffectedDocumentId(), d.getSummaryDocumentId(), d.getVoidedByDocumentId(), d.getCreatedAt(),
                accessUrl, qr);
    }

    /** The platform admin's view of a document's processing state. */
    public DocumentStateRepresentation toStateRepresentation(DocumentModel d, String domainName) {
        return new DocumentStateRepresentation(d.getId(), d.getDomainId(), domainName, d.serieNumero(), d.getStatus(), d.getHoldReason(), d.getNextAttemptAt(),
                d.getAttempts());
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isValueNode() && !value.isNull() ? value.asString() : null;
    }
}
