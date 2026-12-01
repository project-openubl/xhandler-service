package io.github.projectopenubl.xhandler.security;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The permission catalog, single source of truth (DESIGN.md §6): pulpcore-style codenames {@code
 * xhandler.<action>_<model>}. {@link io.github.projectopenubl.xhandler.managers.PermissionSync} mirrors it into the {@code permission} table
 * and derives the locked roles from each permission's {@link Scope} and {@link Level}.
 *
 * <p>Domain permissions are checked by {@link DomainAccess#enter} on one domain; global ones (users,
 * groups, roles) by the identity endpoints.
 */
public enum Permission {

    // Domain, viewer level
    VIEW_DOMAIN(Scope.DOMAIN, Level.VIEWER, "view_domain", "Ver el dominio."),
    VIEW_COMPANY(Scope.DOMAIN, Level.VIEWER, "view_company",
            "Ver empresas, sus series, certificado, credenciales (sin secretos) y autorizaciones PSE."),
    VIEW_DOCUMENT(Scope.DOMAIN, Level.VIEWER, "view_document", "Ver comprobantes, sus eventos, archivos y conformidad."),
    VIEW_DRAFT(Scope.DOMAIN, Level.VIEWER, "view_draft", "Ver borradores."),
    VIEW_TASK(Scope.DOMAIN, Level.VIEWER, "view_task", "Ver las tareas."),
    VIEW_REPORT(Scope.DOMAIN, Level.VIEWER, "view_report", "Ver y descargar reportes."),
    VIEW_RECEPTION(Scope.DOMAIN, Level.VIEWER, "view_reception", "Ver comprobantes recibidos."),
    VIEW_SIRE(Scope.DOMAIN, Level.VIEWER, "view_sire", "Ver periodos SIRE y sus archivos."),
    VIEW_CATALOG(Scope.DOMAIN, Level.VIEWER, "view_catalog", "Ver catálogos (clientes, productos)."),
    VIEW_WEBHOOK(Scope.DOMAIN, Level.VIEWER, "view_webhook", "Ver webhooks y sus entregas."),
    VIEW_SENDER_DOMAIN(Scope.DOMAIN, Level.VIEWER, "view_sender_domain", "Ver dominios de envío de correo."),
    VIEW_EMAIL_SUPPRESSION(Scope.DOMAIN, Level.VIEWER, "view_email_suppression", "Ver direcciones de correo suprimidas."),
    VIEW_NOTIFICATION(Scope.DOMAIN, Level.VIEWER, "view_notification",
            "Ver avisos y marcarlos como leídos; ver preferencias y ajustes de avisos."),

    // Domain, operator level
    EMIT_DOCUMENT(Scope.DOMAIN, Level.OPERATOR, "emit_document",
            "Emitir comprobantes (API, XML firmado, adaptadores y borradores)."),
    VOID_DOCUMENT(Scope.DOMAIN, Level.OPERATOR, "void_document", "Dar de baja comprobantes."),
    HANDLE_DOCUMENT(Scope.DOMAIN, Level.OPERATOR, "handle_document",
            "Reintentar, retener, liberar o marcar como entregado un comprobante."),
    SHARE_DOCUMENT(Scope.DOMAIN, Level.OPERATOR, "share_document", "Enviar comprobantes por correo y gestionar enlaces de acceso."),
    CHANGE_DRAFT(Scope.DOMAIN, Level.OPERATOR, "change_draft", "Crear, editar y eliminar borradores."),
    CHANGE_TASK(Scope.DOMAIN, Level.OPERATOR, "change_task", "Cancelar tareas."),
    DELETE_TASK(Scope.DOMAIN, Level.OPERATOR, "delete_task", "Eliminar tareas terminadas."),
    RUN_REPORT(Scope.DOMAIN, Level.OPERATOR, "run_report", "Generar reportes."),
    ADD_RECEPTION(Scope.DOMAIN, Level.OPERATOR, "add_reception", "Registrar comprobantes recibidos."),
    REQUEST_SIRE(Scope.DOMAIN, Level.OPERATOR, "request_sire", "Pedir propuestas SIRE."),
    CHANGE_CATALOG(Scope.DOMAIN, Level.OPERATOR, "change_catalog", "Crear, editar y eliminar entradas de catálogos."),
    LOOKUP_IDENTITY(Scope.DOMAIN, Level.OPERATOR, "lookup_identity", "Consultar RUC o DNI y guardarlo en el catálogo."),
    REDELIVER_WEBHOOK(Scope.DOMAIN, Level.OPERATOR, "redeliver_webhook", "Reenviar entregas de webhooks."),

    // Domain, admin level
    CHANGE_DOMAIN(Scope.DOMAIN, Level.ADMIN, "change_domain", "Renombrar el dominio o cambiar su descripción."),
    MANAGE_ROLES_DOMAIN(Scope.DOMAIN, Level.ADMIN, "manage_roles_domain", "Asignar y quitar roles en el dominio."),
    ADD_COMPANY(Scope.DOMAIN, Level.ADMIN, "add_company", "Registrar empresas."),
    CHANGE_COMPANY(Scope.DOMAIN, Level.ADMIN, "change_company",
            "Cambiar ajustes, logo, ambiente, verificación y series de una empresa, y desactivarla o reactivarla."),
    DELETE_COMPANY(Scope.DOMAIN, Level.ADMIN, "delete_company",
            "Eliminar empresas con todos sus datos."),
    CHANGE_CERTIFICATE(Scope.DOMAIN, Level.ADMIN, "change_certificate", "Subir el certificado digital de una empresa."),
    CHANGE_CREDENTIAL(Scope.DOMAIN, Level.ADMIN, "change_credential", "Cambiar credenciales (SOL, GRE, SIRE, SMTP, consulta)."),
    MANAGE_PSE(Scope.DOMAIN, Level.ADMIN, "manage_pse", "Autorizar o revocar al PSE y cambiar el modo de emisión."),
    CHANGE_SIRE(Scope.DOMAIN, Level.ADMIN, "change_sire", "Reemplazar propuestas SIRE y descartar una aceptada o revisada."),
    CHANGE_WEBHOOK(Scope.DOMAIN, Level.ADMIN, "change_webhook", "Crear, eliminar y probar webhooks."),
    MANAGE_ADAPTER_TOKEN(Scope.DOMAIN, Level.ADMIN, "manage_adapter_token", "Crear, ver y revocar tokens de adaptadores."),
    CHANGE_SENDER_DOMAIN(Scope.DOMAIN, Level.ADMIN, "change_sender_domain", "Agregar y verificar dominios de envío de correo."),
    CHANGE_EMAIL_SUPPRESSION(Scope.DOMAIN, Level.ADMIN, "change_email_suppression", "Quitar direcciones de la lista de supresión."),
    CHANGE_NOTIFICATION(Scope.DOMAIN, Level.ADMIN, "change_notification", "Cambiar preferencias y ajustes de avisos."),
    EXPORT_DOMAIN(Scope.DOMAIN, Level.ADMIN, "export_domain", "Exportar los datos del dominio y descargar las exportaciones."),

    // Domain, owner level
    DELETE_DOMAIN(Scope.DOMAIN, Level.OWNER, "delete_domain", "Eliminar el dominio sin empresas, para siempre."),

    // Global: domains (pulpcore's core.add_domain, held through the locked role domain_creator)
    ADD_DOMAIN(Scope.GLOBAL, Level.ADMIN, "add_domain", "Crear dominios (y ser su propietario)."),

    // Global: identity and access
    VIEW_USER(Scope.GLOBAL, Level.VIEWER, "view_user", "Ver usuarios."),
    CHANGE_USER(Scope.GLOBAL, Level.ADMIN, "change_user", "Activar y desactivar usuarios."),
    VIEW_GROUP(Scope.GLOBAL, Level.VIEWER, "view_group", "Ver grupos y sus usuarios."),
    ADD_GROUP(Scope.GLOBAL, Level.ADMIN, "add_group", "Crear grupos."),
    CHANGE_GROUP(Scope.GLOBAL, Level.ADMIN, "change_group", "Renombrar grupos y cambiar sus usuarios."),
    DELETE_GROUP(Scope.GLOBAL, Level.ADMIN, "delete_group", "Eliminar grupos."),
    VIEW_ROLE(Scope.GLOBAL, Level.VIEWER, "view_role", "Ver roles."),
    ADD_ROLE(Scope.GLOBAL, Level.ADMIN, "add_role", "Crear roles."),
    CHANGE_ROLE(Scope.GLOBAL, Level.ADMIN, "change_role", "Cambiar roles no bloqueados."),
    DELETE_ROLE(Scope.GLOBAL, Level.ADMIN, "delete_role", "Eliminar roles no bloqueados."),
    MANAGE_ROLES_USER(Scope.GLOBAL, Level.ADMIN, "manage_roles_user", "Asignar y quitar roles a usuarios, en cualquier dominio o globales."),
    MANAGE_ROLES_GROUP(Scope.GLOBAL, Level.ADMIN, "manage_roles_group", "Asignar y quitar roles a grupos, en cualquier dominio o globales.");

    /** Where a permission applies: on one domain (or all, through a global assignment), or platform-wide. */
    public enum Scope {
        DOMAIN,
        GLOBAL;

        public String json() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** The least privileged locked role that includes the permission, from most to least privileged. */
    public enum Level {
        OWNER,
        ADMIN,
        OPERATOR,
        VIEWER;

        /** True when a role of this level includes a permission of level {@code permission}. */
        public boolean includes(Level permission) {
            return ordinal() <= permission.ordinal();
        }
    }

    public static final String PREFIX = "xhandler.";

    private static final Map<String, Permission> BY_CODENAME =
            Arrays.stream(values()).collect(Collectors.toUnmodifiableMap(Permission::codename, Function.identity()));

    private final Scope scope;
    private final Level level;
    private final String codename;
    private final String description;

    Permission(Scope scope, Level level, String action, String description) {
        this.scope = scope;
        this.level = level;
        this.codename = PREFIX + action;
        this.description = description;
    }

    public Scope scope() {
        return scope;
    }

    public Level level() {
        return level;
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

    /** Permissions of {@code scope} up to {@code level}. */
    public static Set<Permission> of(Scope scope, Level level) {
        EnumSet<Permission> set = EnumSet.noneOf(Permission.class);
        for (Permission p : values()) {
            if (p.scope == scope && level.includes(p.level)) {
                set.add(p);
            }
        }
        return set;
    }

    /** Codenames of the domain permissions among {@code codenames} (global ones dropped). */
    public static Set<String> domainOnly(java.util.Collection<String> codenames) {
        return codenames.stream()
                .filter(c -> byCodename(c).map(p -> p.scope == Scope.DOMAIN).orElse(false))
                .collect(Collectors.toCollection(java.util.TreeSet::new));
    }

    /** Codenames of the global permissions among {@code codenames}. */
    public static Set<String> globalOnly(java.util.Collection<String> codenames) {
        return codenames.stream()
                .filter(c -> byCodename(c).map(p -> p.scope == Scope.GLOBAL).orElse(false))
                .collect(Collectors.toCollection(java.util.TreeSet::new));
    }
}
