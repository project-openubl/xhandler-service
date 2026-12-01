package io.github.projectopenubl.xhandler.security;

import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The permission catalog, single source of truth (DESIGN.md §6), as pulpcore's Django permissions:
 * codenames {@code xhandler.<action>_<model>}, each about one model (its content type). {@link
 * io.github.projectopenubl.xhandler.managers.PermissionSync} mirrors it into the {@code permission}
 * table; {@link LockedRole} groups it into the locked roles of each model.
 *
 * <p>A permission is granted by a role assigned globally, on a domain (permissions on the objects
 * inside it: every model but the domain itself and the platform's users, groups and roles) or on
 * one object of its model (pulpcore's ObjectRolePermissionBackend, see {@link Rbac}).
 */
public enum Permission {

    // Domains (pulpcore's core.*_domain)
    ADD_DOMAIN(Model.DOMAIN, "add_domain", "Crear dominios (y ser su propietario)."),
    VIEW_DOMAIN(Model.DOMAIN, "view_domain", "Ver el dominio."),
    CHANGE_DOMAIN(Model.DOMAIN, "change_domain", "Cambiar el dominio: nombre, descripción, etiquetas y almacenamiento."),
    DELETE_DOMAIN(Model.DOMAIN, "delete_domain", "Eliminar el dominio, para siempre."),
    MANAGE_ROLES_DOMAIN(Model.DOMAIN, "manage_roles_domain", "Gestionar los roles del dominio."),

    // Companies
    ADD_COMPANY(Model.COMPANY, "add_company", "Registrar empresas."),
    VIEW_COMPANY(Model.COMPANY, "view_company",
            "Ver empresas, sus series, certificado, credenciales (sin secretos) y autorizaciones PSE."),
    CHANGE_COMPANY(Model.COMPANY, "change_company",
            "Cambiar ajustes, logo, ambiente, verificación y series de una empresa, y desactivarla o reactivarla."),
    DELETE_COMPANY(Model.COMPANY, "delete_company", "Eliminar empresas con todos sus datos."),
    CHANGE_CERTIFICATE(Model.COMPANY, "change_certificate", "Subir el certificado digital de una empresa."),
    CHANGE_CREDENTIAL(Model.COMPANY, "change_credential", "Cambiar credenciales (SOL, GRE, SIRE, SMTP, consulta)."),
    MANAGE_PSE(Model.COMPANY, "manage_pse", "Autorizar o revocar al PSE y cambiar el modo de emisión."),
    MANAGE_ADAPTER_TOKEN(Model.COMPANY, "manage_adapter_token", "Crear, ver y revocar tokens de adaptadores."),
    LOOKUP_IDENTITY(Model.COMPANY, "lookup_identity", "Consultar RUC o DNI y guardarlo en el catálogo."),

    // Documents
    VIEW_DOCUMENT(Model.DOCUMENT, "view_document", "Ver comprobantes, sus eventos, archivos y conformidad."),
    EMIT_DOCUMENT(Model.DOCUMENT, "emit_document", "Emitir comprobantes (API, XML firmado, adaptadores y borradores)."),
    VOID_DOCUMENT(Model.DOCUMENT, "void_document", "Dar de baja comprobantes."),
    HANDLE_DOCUMENT(Model.DOCUMENT, "handle_document", "Reintentar, retener, liberar o marcar como entregado un comprobante."),
    SHARE_DOCUMENT(Model.DOCUMENT, "share_document", "Enviar comprobantes por correo y gestionar enlaces de acceso."),

    // Drafts
    VIEW_DRAFT(Model.DRAFT, "view_draft", "Ver borradores."),
    CHANGE_DRAFT(Model.DRAFT, "change_draft", "Crear, editar y eliminar borradores."),

    // Reports
    VIEW_REPORT(Model.REPORT, "view_report", "Ver y descargar reportes."),
    RUN_REPORT(Model.REPORT, "run_report", "Generar reportes."),

    // Receptions
    VIEW_RECEPTION(Model.RECEPTION, "view_reception", "Ver comprobantes recibidos."),
    ADD_RECEPTION(Model.RECEPTION, "add_reception", "Registrar comprobantes recibidos."),

    // SIRE periods
    VIEW_SIRE(Model.SIRE, "view_sire", "Ver periodos SIRE y sus archivos."),
    REQUEST_SIRE(Model.SIRE, "request_sire", "Pedir propuestas SIRE."),
    CHANGE_SIRE(Model.SIRE, "change_sire", "Reemplazar propuestas SIRE y descartar una aceptada o revisada."),

    // Catalogs
    VIEW_CATALOG(Model.CATALOG, "view_catalog", "Ver catálogos (clientes, productos)."),
    CHANGE_CATALOG(Model.CATALOG, "change_catalog", "Crear, editar y eliminar entradas de catálogos."),

    // Webhooks
    VIEW_WEBHOOK(Model.WEBHOOK, "view_webhook", "Ver webhooks y sus entregas."),
    CHANGE_WEBHOOK(Model.WEBHOOK, "change_webhook", "Crear, eliminar y probar webhooks."),
    REDELIVER_WEBHOOK(Model.WEBHOOK, "redeliver_webhook", "Reenviar entregas de webhooks."),

    // Sender domains, email suppressions, notifications
    VIEW_SENDER_DOMAIN(Model.SENDER_DOMAIN, "view_senderdomain", "Ver dominios de envío de correo."),
    CHANGE_SENDER_DOMAIN(Model.SENDER_DOMAIN, "change_senderdomain", "Agregar y verificar dominios de envío de correo."),
    VIEW_EMAIL_SUPPRESSION(Model.EMAIL_SUPPRESSION, "view_emailsuppression", "Ver direcciones de correo suprimidas."),
    CHANGE_EMAIL_SUPPRESSION(Model.EMAIL_SUPPRESSION, "change_emailsuppression", "Quitar direcciones de la lista de supresión."),
    VIEW_NOTIFICATION(Model.NOTIFICATION, "view_notification",
            "Ver avisos y marcarlos como leídos; ver preferencias y ajustes de avisos."),
    CHANGE_NOTIFICATION(Model.NOTIFICATION, "change_notification", "Cambiar preferencias y ajustes de avisos."),

    // Sending holds (paused sending to SUNAT for the domain or one company)
    VIEW_SENDING_HOLD(Model.SENDING_HOLD, "view_sendinghold", "Ver las pausas de envío a SUNAT."),
    ADD_SENDING_HOLD(Model.SENDING_HOLD, "add_sendinghold", "Pausar el envío a SUNAT del dominio o de una empresa."),
    DELETE_SENDING_HOLD(Model.SENDING_HOLD, "delete_sendinghold", "Reanudar el envío a SUNAT (quitar una pausa)."),

    // Tasks (pulpcore's core.*_task)
    ADD_TASK(Model.TASK, "add_task", "Despachar la tarea (rol de quien la despachó)."),
    VIEW_TASK(Model.TASK, "view_task", "Ver las tareas."),
    CHANGE_TASK(Model.TASK, "change_task", "Cancelar tareas."),
    DELETE_TASK(Model.TASK, "delete_task", "Eliminar tareas terminadas."),
    MANAGE_ROLES_TASK(Model.TASK, "manage_roles_task", "Gestionar los roles de una tarea."),

    // Groups (pulpcore's core.*_group); users, roles and assignments are superuser-only, as pulp
    ADD_GROUP(Model.GROUP, "add_group", "Crear grupos."),
    VIEW_GROUP(Model.GROUP, "view_group", "Ver grupos y sus usuarios."),
    CHANGE_GROUP(Model.GROUP, "change_group", "Renombrar grupos y cambiar sus usuarios."),
    DELETE_GROUP(Model.GROUP, "delete_group", "Eliminar grupos."),
    MANAGE_ROLES_GROUP(Model.GROUP, "manage_roles_group", "Gestionar los roles de un grupo.");

    /** The models permissions are about (pulpcore's content types, {@code app_label.model}). */
    public enum Model {
        DOMAIN("domain", false),
        COMPANY("company", true),
        DOCUMENT("document", true),
        DRAFT("draft", true),
        REPORT("report", true),
        RECEPTION("reception", true),
        SIRE("sire", true),
        CATALOG("catalog", true),
        WEBHOOK("webhook", true),
        SENDER_DOMAIN("senderdomain", true),
        EMAIL_SUPPRESSION("emailsuppression", true),
        NOTIFICATION("notification", true),
        SENDING_HOLD("sendinghold", true),
        TASK("task", true),
        GROUP("group", false),
        USER("user", false),
        ROLE("role", false);

        private final String label;
        private final boolean domainScoped;

        Model(String label, boolean domainScoped) {
            this.label = label;
            this.domainScoped = domainScoped;
        }

        /** The content type's name, as stored in {@code permission.content_type} and role assignments. */
        public String label() {
            return label;
        }

        /** Whether its objects live in a domain (pulp: the model has {@code pulp_domain}). */
        public boolean domainScoped() {
            return domainScoped;
        }

        /** The PRN of an object of this model, {@code prn:xhandler.<model>:<id>}. */
        public String prn(Object id) {
            return "prn:xhandler." + label + ":" + id;
        }

        public static Optional<Model> byLabel(String label) {
            return Arrays.stream(values()).filter(m -> m.label.equals(label)).findFirst();
        }
    }

    public static final String PREFIX = "xhandler.";

    private static final Map<String, Permission> BY_CODENAME =
            Arrays.stream(values()).collect(Collectors.toUnmodifiableMap(Permission::codename, Function.identity()));

    private final Model model;
    private final String codename;
    private final String description;

    Permission(Model model, String action, String description) {
        this.model = model;
        this.codename = PREFIX + action;
        this.description = description;
    }

    public Model model() {
        return model;
    }

    public String codename() {
        return codename;
    }

    public String description() {
        return description;
    }

    public static Optional<Permission> byCodename(String codename) {
        return Optional.ofNullable(BY_CODENAME.get(codename));
    }

    public static Permission of(String codename) {
        return byCodename(codename).orElseThrow(() -> new IllegalArgumentException("unknown permission " + codename));
    }

    public static Set<String> codenames(Set<Permission> permissions) {
        return permissions.stream().map(Permission::codename).collect(Collectors.toCollection(java.util.TreeSet::new));
    }
}
