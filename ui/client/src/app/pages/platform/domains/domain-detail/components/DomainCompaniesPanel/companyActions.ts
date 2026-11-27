/** The platform's per-company switches (DESIGN.md §24.2). */
export type CompanyAction = "hold" | "release";

export const EMISSION_MODE_LABELS: Record<string, string> = {
  software: "Software",
  pse: "PSE",
};

interface ICompanyActionConfirmation {
  title: string;
  body: string;
  confirmLabel: string;
}

/** What the confirmation says, naming the company and its domain (ADR 0012). */
export const companyActionConfirmation = ({
  action,
  companyName,
  domainName,
}: {
  action: CompanyAction;
  companyName: string;
  domainName: string;
}): ICompanyActionConfirmation => {
  switch (action) {
    case "hold":
      return {
        title: "¿Pausar los envíos de la empresa?",
        body: `Ningún comprobante de ${companyName} (${domainName}) se enviará a SUNAT hasta que reanudes sus envíos.`,
        confirmLabel: "Pausar envíos",
      };
    case "release":
      return {
        title: "¿Reanudar los envíos de la empresa?",
        body: `Los comprobantes pendientes de ${companyName} (${domainName}) se enviarán a SUNAT.`,
        confirmLabel: "Reanudar envíos",
      };
  }
};
