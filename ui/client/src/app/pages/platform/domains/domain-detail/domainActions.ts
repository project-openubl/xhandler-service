/** Actions on the whole domain that ask for confirmation (ADR 0012). */
export type DomainAction = "hold" | "release";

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
  }
};
