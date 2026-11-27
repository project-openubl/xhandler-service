import type { AdminDomain } from "@app/client/xhandler-admin";

/** Actions on the whole domain that ask for confirmation (ADR 0012). */
export type DomainAction =
  | "hold"
  | "release"
  | "audit-hold-on"
  | "audit-hold-off"
  | "archive-plan-on"
  | "archive-plan-off"
  | "cancel-exit";

interface IDomainActionConfirmation {
  title: string;
  body: string;
  confirmLabel: string;
}

/** What each confirmation says, naming the domain it affects. */
export const domainActionConfirmation = ({
  action,
  domainName,
}: {
  action: DomainAction;
  domainName: string;
}): IDomainActionConfirmation => {
  switch (action) {
    case "hold":
      return {
        title: "¿Pausar todos los envíos del dominio?",
        body: `Ningún comprobante de ${domainName}, de ninguna de sus empresas, se enviará a SUNAT hasta que reanudes sus envíos.`,
        confirmLabel: "Pausar envíos",
      };
    case "release":
      return {
        title: "¿Reanudar los envíos del dominio?",
        body: `Los comprobantes pendientes de ${domainName} se enviarán a SUNAT.`,
        confirmLabel: "Reanudar envíos",
      };
    case "audit-hold-on":
      return {
        title: "¿Retener los datos por auditoría?",
        body: `Los datos de ${domainName} no se borrarán, aunque llegue su fecha de eliminación, hasta que quites la retención.`,
        confirmLabel: "Retener datos",
      };
    case "audit-hold-off":
      return {
        title: "¿Quitar la retención por auditoría?",
        body: `Los datos de ${domainName} se borrarán en su fecha de eliminación, si la tiene.`,
        confirmLabel: "Quitar retención",
      };
    case "archive-plan-on":
      return {
        title: "¿Activar el plan de archivo?",
        body: `${domainName} conserva sus datos sin fecha de eliminación mientras tenga el plan de archivo.`,
        confirmLabel: "Activar plan de archivo",
      };
    case "archive-plan-off":
      return {
        title: "¿Quitar el plan de archivo?",
        body: `Si ${domainName} salió de la plataforma, sus datos tendrán de nuevo fecha de eliminación (2 años desde ahora).`,
        confirmLabel: "Quitar plan de archivo",
      };
    case "cancel-exit":
      return {
        title: "¿Cancelar la salida del dominio?",
        body: `${domainName} vuelve a estar activa: podrá emitir y anular de nuevo, y sus datos dejan de tener fecha de eliminación.`,
        confirmLabel: "Cancelar salida",
      };
  }
};

/** Why the exit can't be canceled, or undefined when it can. */
export const cancelExitUnavailable = (
  domain: AdminDomain,
): string | undefined =>
  domain.status === "exited"
    ? undefined
    : "Solo se cancela la salida de un dominio que salió de la plataforma.";
