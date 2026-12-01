/** `domain.status` (active, suspended, deleting) in Spanish, for the domain's and the platform's pages. */
export const DOMAIN_STATUS_LABELS: Record<string, string> = {
  active: "Activo",
  deleting: "Eliminándose",
  migrating: "Migrando sus archivos",
  suspended: "Suspendido",
};

/** A domain status's label, or the raw value when it is unknown. */
export const domainStatusLabel = (status: string | undefined): string =>
  (status && DOMAIN_STATUS_LABELS[status]) || status || "-";
