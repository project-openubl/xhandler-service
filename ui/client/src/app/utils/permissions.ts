/**
 * xhandler's permission codenames (`Permission.java`, ADR 0004): each with the action it allows,
 * worded to follow "No tienes permiso para …".
 */
export const DOMAIN_PERMISSION_ACTIONS = {
  "xhandler.view_domain": "ver el dominio",
  "xhandler.view_company": "ver las empresas",
  "xhandler.view_document": "ver los comprobantes",
  "xhandler.view_draft": "ver los borradores",
  "xhandler.view_task": "ver las tareas",
  "xhandler.view_report": "ver los reportes",
  "xhandler.view_reception": "ver las recepciones",
  "xhandler.view_sire": "ver SIRE",
  "xhandler.view_catalog": "ver los catálogos",
  "xhandler.view_webhook": "ver los webhooks",
  "xhandler.view_senderdomain": "ver los dominios de envío",
  "xhandler.view_emailsuppression": "ver las direcciones suprimidas",
  "xhandler.view_notification": "ver los avisos",
  "xhandler.emit_document": "emitir comprobantes",
  "xhandler.void_document": "dar de baja comprobantes",
  "xhandler.handle_document": "reintentar, retener o liberar comprobantes",
  "xhandler.share_document": "compartir comprobantes",
  "xhandler.change_draft": "editar borradores",
  "xhandler.change_task": "cancelar tareas",
  "xhandler.delete_task": "eliminar tareas terminadas",
  "xhandler.run_report": "generar reportes",
  "xhandler.add_reception": "registrar recepciones",
  "xhandler.request_sire": "pedir propuestas SIRE",
  "xhandler.change_catalog": "editar los catálogos",
  "xhandler.lookup_identity": "consultar RUC o DNI",
  "xhandler.redeliver_webhook": "reenviar entregas de webhooks",
  "xhandler.change_domain": "cambiar el dominio",
  "xhandler.manage_roles_domain": "asignar roles",
  "xhandler.add_company": "registrar empresas",
  "xhandler.change_company": "cambiar la empresa",
  "xhandler.delete_company": "eliminar la empresa",
  "xhandler.change_certificate": "subir el certificado",
  "xhandler.change_credential": "cambiar las credenciales",
  "xhandler.manage_pse": "gestionar el PSE",
  "xhandler.change_sire": "reemplazar o descartar propuestas SIRE",
  "xhandler.change_webhook": "cambiar los webhooks",
  "xhandler.manage_adapter_token": "gestionar los tokens de adaptadores",
  "xhandler.change_senderdomain": "cambiar los dominios de envío",
  "xhandler.change_emailsuppression": "quitar direcciones suprimidas",
  "xhandler.change_notification": "cambiar los ajustes de avisos",
  "xhandler.view_sendinghold": "ver las pausas de envío a SUNAT",
  "xhandler.add_sendinghold": "pausar el envío a SUNAT",
  "xhandler.delete_sendinghold": "reanudar el envío a SUNAT",
  "xhandler.delete_domain": "eliminar el dominio",
} as const satisfies Record<string, string>;

export type DomainPermission = keyof typeof DOMAIN_PERMISSION_ACTIONS;

/**
 * What the UI gates platform-wide actions with: model-level permissions (pulpcore's global roles:
 * creating domains, the groups) and the superuser-only actions on users, roles and role
 * assignments ({@link SUPERUSER_ONLY}), which pulpcore leaves to its superuser.
 */
export const GLOBAL_PERMISSION_ACTIONS = {
  "xhandler.add_domain": "crear dominios",
  "xhandler.view_user": "ver usuarios",
  "xhandler.change_user": "activar o desactivar usuarios",
  "xhandler.view_role": "ver roles",
  "xhandler.add_role": "crear roles",
  "xhandler.change_role": "cambiar roles",
  "xhandler.delete_role": "eliminar roles",
  "xhandler.manage_roles_user": "asignar roles a usuarios",
  "xhandler.view_group": "ver grupos",
  "xhandler.add_group": "crear grupos",
  "xhandler.change_group": "cambiar grupos",
  "xhandler.delete_group": "eliminar grupos",
  "xhandler.manage_roles_group": "gestionar los roles de un grupo",
  "xhandler.view_accesspolicy": "ver las políticas de acceso",
  "xhandler.change_accesspolicy": "cambiar las políticas de acceso",
} as const satisfies Record<string, string>;

export type GlobalPermission = keyof typeof GLOBAL_PERMISSION_ACTIONS;

/**
 * Gates no role grants: pulpcore's users, roles and role-assignment endpoints have no access policy,
 * so only the superuser (`platform-admin`) may use them.
 */
export const SUPERUSER_ONLY: ReadonlySet<GlobalPermission> = new Set([
  "xhandler.view_accesspolicy",
  "xhandler.change_accesspolicy",
  "xhandler.view_user",
  "xhandler.change_user",
  "xhandler.view_role",
  "xhandler.add_role",
  "xhandler.change_role",
  "xhandler.delete_role",
  "xhandler.manage_roles_user",
  "xhandler.manage_roles_group",
]);

/** The permissions that open the Administración section (any of them). */
export const ADMIN_VIEW_PERMISSIONS = [
  "xhandler.view_user",
  "xhandler.view_group",
  "xhandler.view_role",
] as const satisfies readonly GlobalPermission[];

/** What `GatedButton` and menu items spread: disabled with the reason, or nothing. */
export interface IGateProps {
  isAriaDisabled?: boolean;
  tooltipProps?: { content: string };
}

/** The props that disable an action the user has no permission for, with the reason. */
export const deniedProps = (action: string): IGateProps => ({
  isAriaDisabled: true,
  tooltipProps: { content: `No tienes permiso para ${action}.` },
});
