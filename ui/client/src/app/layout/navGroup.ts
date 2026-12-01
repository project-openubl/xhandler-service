export type NavGroup =
  | "inicio"
  | "sistema"
  | "comprobantes"
  | "monitoreo"
  | "administracion"
  | "plataforma"
  | "padron"
  | "cuenta";

/** Domain page (`/dominios/$domain/<page>`) → its group, as Pulp groups its pages (ADR 0001). */
const GROUP_OF_DOMAIN_PAGE: Record<string, NavGroup> = {
  empresas: "comprobantes",
  documentos: "comprobantes",
  borradores: "comprobantes",
  trabajos: "monitoreo",
};

/** The sidebar group of an address: the top segment, and for domain pages the page below it. */
export const navGroupOf = (pathname: string): NavGroup => {
  const [, top, , page] = pathname.split("/");
  switch (top) {
    case "dominios":
      return GROUP_OF_DOMAIN_PAGE[page ?? ""] ?? "sistema";
    case "estado":
      return "monitoreo";
    case "administracion":
    case "plataforma":
    case "padron":
      return top;
    case "perfil":
      return "cuenta";
    default:
      return "inicio";
  }
};
