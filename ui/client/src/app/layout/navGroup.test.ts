import { describe, expect, it } from "vitest";

import { navGroupOf } from "./navGroup";

describe("navGroupOf", () => {
  it("groups a domain's pages as Pulp does", () => {
    expect(navGroupOf("/dominios")).toBe("sistema");
    expect(navGroupOf("/dominios/bodega/configuracion")).toBe("sistema");
    expect(navGroupOf("/dominios/bodega/acceso")).toBe("sistema");
    expect(navGroupOf("/dominios/bodega/empresas")).toBe("comprobantes");
    expect(navGroupOf("/dominios/bodega/empresas/c1/sire")).toBe(
      "comprobantes",
    );
    expect(navGroupOf("/dominios/bodega/documentos/d1")).toBe("comprobantes");
    expect(navGroupOf("/dominios/bodega/trabajos")).toBe("monitoreo");
  });

  it("groups the other areas by their top segment", () => {
    expect(navGroupOf("/")).toBe("inicio");
    expect(navGroupOf("/estado")).toBe("monitoreo");
    expect(navGroupOf("/plataforma/dominios")).toBe("plataforma");
    expect(navGroupOf("/administracion/usuarios")).toBe("administracion");
    expect(navGroupOf("/padron/consulta")).toBe("padron");
    expect(navGroupOf("/perfil")).toBe("cuenta");
  });
});
