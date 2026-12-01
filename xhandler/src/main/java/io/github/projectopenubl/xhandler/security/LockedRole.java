package io.github.projectopenubl.xhandler.security;

import static io.github.projectopenubl.xhandler.security.Permission.*;

import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;

/**
 * The locked roles, as each pulpcore viewset's {@code LOCKED_ROLES} (core.domain_*, core.task_*,
 * core.group_*, pulp_file's filerepository_*): {@code <model>_creator} holds the add permission,
 * {@code <model>_owner} every permission on the model, {@code <model>_viewer} the view permission.
 * {@link io.github.projectopenubl.xhandler.managers.PermissionSync} creates them at startup and the
 * API refuses to change them ("The role is locked.").
 */
public enum LockedRole {
    DOMAIN_CREATOR("domain_creator", "Crea dominios.", EnumSet.of(ADD_DOMAIN)),
    DOMAIN_OWNER("domain_owner", "Todas las acciones sobre un dominio.",
            EnumSet.of(VIEW_DOMAIN, CHANGE_DOMAIN, DELETE_DOMAIN, MANAGE_ROLES_DOMAIN)),
    DOMAIN_VIEWER("domain_viewer", "Ve un dominio.", EnumSet.of(VIEW_DOMAIN)),
    COMPANY_CREATOR("company_creator", "Registra empresas.", EnumSet.of(ADD_COMPANY)),
    COMPANY_OWNER("company_owner", "Todas las acciones sobre una empresa.",
            EnumSet.of(VIEW_COMPANY, CHANGE_COMPANY, DELETE_COMPANY, CHANGE_CERTIFICATE, CHANGE_CREDENTIAL, MANAGE_PSE,
                    MANAGE_ADAPTER_TOKEN, LOOKUP_IDENTITY)),
    COMPANY_VIEWER("company_viewer", "Ve empresas.", EnumSet.of(VIEW_COMPANY)),
    DOCUMENT_OWNER("document_owner", "Todas las acciones sobre comprobantes.",
            EnumSet.of(VIEW_DOCUMENT, EMIT_DOCUMENT, VOID_DOCUMENT, HANDLE_DOCUMENT, SHARE_DOCUMENT)),
    DOCUMENT_VIEWER("document_viewer", "Ve comprobantes.", EnumSet.of(VIEW_DOCUMENT)),
    DRAFT_OWNER("draft_owner", "Todas las acciones sobre borradores.", EnumSet.of(VIEW_DRAFT, CHANGE_DRAFT)),
    DRAFT_VIEWER("draft_viewer", "Ve borradores.", EnumSet.of(VIEW_DRAFT)),
    REPORT_OWNER("report_owner", "Genera y ve reportes.", EnumSet.of(VIEW_REPORT, RUN_REPORT)),
    REPORT_VIEWER("report_viewer", "Ve reportes.", EnumSet.of(VIEW_REPORT)),
    RECEPTION_OWNER("reception_owner", "Registra y ve comprobantes recibidos.", EnumSet.of(VIEW_RECEPTION, ADD_RECEPTION)),
    RECEPTION_VIEWER("reception_viewer", "Ve comprobantes recibidos.", EnumSet.of(VIEW_RECEPTION)),
    SIRE_OWNER("sire_owner", "Todas las acciones sobre periodos SIRE.", EnumSet.of(VIEW_SIRE, REQUEST_SIRE, CHANGE_SIRE)),
    SIRE_VIEWER("sire_viewer", "Ve periodos SIRE.", EnumSet.of(VIEW_SIRE)),
    CATALOG_OWNER("catalog_owner", "Todas las acciones sobre catálogos.", EnumSet.of(VIEW_CATALOG, CHANGE_CATALOG)),
    CATALOG_VIEWER("catalog_viewer", "Ve catálogos.", EnumSet.of(VIEW_CATALOG)),
    WEBHOOK_OWNER("webhook_owner", "Todas las acciones sobre webhooks.", EnumSet.of(VIEW_WEBHOOK, CHANGE_WEBHOOK, REDELIVER_WEBHOOK)),
    WEBHOOK_VIEWER("webhook_viewer", "Ve webhooks.", EnumSet.of(VIEW_WEBHOOK)),
    SENDER_DOMAIN_OWNER("senderdomain_owner", "Gestiona dominios de envío de correo.",
            EnumSet.of(VIEW_SENDER_DOMAIN, CHANGE_SENDER_DOMAIN)),
    SENDER_DOMAIN_VIEWER("senderdomain_viewer", "Ve dominios de envío de correo.", EnumSet.of(VIEW_SENDER_DOMAIN)),
    EMAIL_SUPPRESSION_OWNER("emailsuppression_owner", "Gestiona la lista de supresión de correo.",
            EnumSet.of(VIEW_EMAIL_SUPPRESSION, CHANGE_EMAIL_SUPPRESSION)),
    EMAIL_SUPPRESSION_VIEWER("emailsuppression_viewer", "Ve la lista de supresión de correo.", EnumSet.of(VIEW_EMAIL_SUPPRESSION)),
    NOTIFICATION_OWNER("notification_owner", "Gestiona avisos y sus ajustes.", EnumSet.of(VIEW_NOTIFICATION, CHANGE_NOTIFICATION)),
    NOTIFICATION_VIEWER("notification_viewer", "Ve avisos.", EnumSet.of(VIEW_NOTIFICATION)),
    SENDING_HOLD_OWNER("sendinghold_owner", "Pausa y reanuda el envío a SUNAT.",
            EnumSet.of(VIEW_SENDING_HOLD, ADD_SENDING_HOLD, DELETE_SENDING_HOLD)),
    SENDING_HOLD_VIEWER("sendinghold_viewer", "Ve las pausas de envío a SUNAT.", EnumSet.of(VIEW_SENDING_HOLD)),
    TASK_OWNER("task_owner", "Todas las acciones sobre una tarea.",
            EnumSet.of(VIEW_TASK, CHANGE_TASK, DELETE_TASK, MANAGE_ROLES_TASK)),
    TASK_VIEWER("task_viewer", "Ve tareas.", EnumSet.of(VIEW_TASK)),
    /** pulp's core.task_user_dispatcher: the user who dispatched a task, on that task. */
    TASK_USER_DISPATCHER("task_user_dispatcher", "Quien despachó la tarea (no se asigna a mano).", EnumSet.of(ADD_TASK)),
    GROUP_CREATOR("group_creator", "Crea grupos.", EnumSet.of(ADD_GROUP)),
    GROUP_OWNER("group_owner", "Todas las acciones sobre un grupo.",
            EnumSet.of(VIEW_GROUP, CHANGE_GROUP, DELETE_GROUP, MANAGE_ROLES_GROUP)),
    GROUP_VIEWER("group_viewer", "Ve grupos.", EnumSet.of(VIEW_GROUP));

    private final String roleName;
    private final String description;
    private final Set<Permission> permissions;

    LockedRole(String name, String description, Set<Permission> permissions) {
        this.roleName = Permission.PREFIX + name;
        this.description = description;
        this.permissions = Set.copyOf(permissions);
    }

    public String roleName() {
        return roleName;
    }

    public String description() {
        return description;
    }

    public Set<Permission> permissions() {
        return permissions;
    }

    public Set<String> codenames() {
        return Permission.codenames(permissions);
    }

    public static Optional<LockedRole> byName(String name) {
        for (LockedRole role : values()) {
            if (role.roleName.equals(name)) {
                return Optional.of(role);
            }
        }
        return Optional.empty();
    }
}
