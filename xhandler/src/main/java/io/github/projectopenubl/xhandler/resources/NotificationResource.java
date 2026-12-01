package io.github.projectopenubl.xhandler.resources;

import io.github.projectopenubl.xhandler.representations.idm.PreferenceRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.NotificationSettingsRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.NotificationRepresentation;
import io.github.projectopenubl.xhandler.models.DomainProvider;
import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import io.github.projectopenubl.xhandler.representations.idm.PageRepresentation;
import io.github.projectopenubl.xhandler.managers.AuditManager;
import io.github.projectopenubl.xhandler.security.Permission;
import io.github.projectopenubl.xhandler.models.DomainModel;
import io.github.projectopenubl.xhandler.security.DomainAccess;
import io.github.projectopenubl.xhandler.security.DomainScope;
import io.github.projectopenubl.xhandler.models.NotificationProvider;
import jakarta.transaction.Transactional;
import jakarta.validation.Valid;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Response;
import java.util.List;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;

/** In-app notifications and their preferences (DESIGN.md §26.6). */
@Path("/{domain}/api/v1")
public class NotificationResource {

    private final DomainProvider domainProvider;




    private final DomainAccess access;
    private final NotificationProvider notificationProvider;
    private final AuditManager auditor;

    public NotificationResource(DomainAccess access, NotificationProvider notificationProvider, AuditManager auditor, DomainProvider domainProvider) {
        this.domainProvider = domainProvider;
        this.access = access;
        this.notificationProvider = notificationProvider;
        this.auditor = auditor;
    }

    @Operation(operationId = "listNotifications")
    @GET
    @Path("/notifications")
    @Transactional
    public PageRepresentation<NotificationRepresentation> list(@PathParam("domain") String domainName, @QueryParam("unread") Boolean unread,
            @QueryParam("limit") Integer limit, @QueryParam("offset") Integer offset) {
        UUID domainId = access.idOf(domainName);
        access.enter(domainId, Permission.VIEW_NOTIFICATION);
        int size = PageRepresentation.limit(limit);
        int from = PageRepresentation.offset(offset);
        return PageRepresentation.of(notificationProvider.getNotifications(Boolean.TRUE.equals(unread), size, from).stream()
                .map(r -> new NotificationRepresentation(r.id(), r.kind(), r.title(), r.body(), r.documentId(), r.createdAt(), r.readAt())).toList(),
                notificationProvider.countNotifications(Boolean.TRUE.equals(unread)), size, from);
    }

    @APIResponse(responseCode = "204", description = "Notificación marcada como leída.")
    @Operation(operationId = "markNotificationRead")
    @POST
    @Path("/notifications/{id}/read")
    @Transactional
    public Response read(@PathParam("domain") String domainName, @PathParam("id") UUID id) {
        UUID domainId = access.idOf(domainName);
        access.enter(domainId, Permission.VIEW_NOTIFICATION);
        if (!notificationProvider.markNotificationRead(id)) {
            throw ApiException.notFound();
        }
        return Response.noContent().build();
    }

    @APIResponse(responseCode = "204", description = "Notificaciones marcadas como leídas.")
    @Operation(operationId = "markAllNotificationsRead")
    @POST
    @Path("/notifications/read-all")
    @Transactional
    public Response readAll(@PathParam("domain") String domainName) {
        UUID domainId = access.idOf(domainName);
        access.enter(domainId, Permission.VIEW_NOTIFICATION);
        notificationProvider.markAllNotificationsRead();
        return Response.noContent().build();
    }

    @Operation(operationId = "getNotificationPreferences")
    @GET
    @Path("/notification-preferences")
    @Transactional
    public List<PreferenceRepresentation> preferences(@PathParam("domain") String domainName) {
        UUID domainId = access.idOf(domainName);
        access.enter(domainId, Permission.VIEW_NOTIFICATION);
        return notificationProvider.getNotificationPreferences().stream().map(r -> new PreferenceRepresentation(r.kind(), r.email(), r.inApp())).toList();
    }

    @Operation(operationId = "setNotificationPreferences")
    @PUT
    @Path("/notification-preferences")
    @Transactional
    public List<PreferenceRepresentation> setPreferences(@PathParam("domain") String domainName, List<@Valid PreferenceRepresentation> preferences) {
        UUID domainId = access.idOf(domainName);
        DomainScope scope = access.enter(domainId, Permission.CHANGE_NOTIFICATION);
        for (PreferenceRepresentation p : preferences) {
            notificationProvider.setNotificationPreference(domainId, p.kind(), p.email(), p.inApp());
        }
        auditor.record(scope, "notification.preferences_updated", "domain", domainId);
        return preferences(domainName);
    }

    @Operation(operationId = "getNotificationSettings", summary = "Correo al que se envían las notificaciones del dominio")
    @GET
    @Path("/notification-settings")
    @Transactional
    public NotificationSettingsRepresentation getSettings(@PathParam("domain") String domainName) {
        UUID domainId = access.idOf(domainName);
        access.enter(domainId, Permission.VIEW_NOTIFICATION);
        DomainModel domain = domainProvider.getDomain(domainId).orElse(null);
        if (domain == null) {
            throw ApiException.notFound();
        }
        return new NotificationSettingsRepresentation(domain.getNotificationEmail());
    }

    @Operation(operationId = "updateNotificationSettings")
    @PUT
    @Path("/notification-settings")
    @Transactional
    public NotificationSettingsRepresentation settings(@PathParam("domain") String domainName, @Valid NotificationSettingsRepresentation settings) {
        UUID domainId = access.idOf(domainName);
        DomainScope scope = access.enter(domainId, Permission.CHANGE_NOTIFICATION);
        DomainModel domain = domainProvider.getDomainForUpdate(domainId).orElse(null);
        domain.setNotificationEmail(settings.notificationEmail() == null || settings.notificationEmail().isBlank()
                ? null : settings.notificationEmail().strip());
        auditor.record(scope, "domain.notification_email_changed", "domain", domainId);
        return new NotificationSettingsRepresentation(domain.getNotificationEmail());
    }
}
