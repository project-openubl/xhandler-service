import { describe, expect, it } from "vitest";

import type { CompanyView } from "@app/client/xhandler";

import {
  companySettingsSchema,
  settingsChanges,
  settingsDefaults,
} from "./companySettings";

/** A company with only the given fields set (the identity fields are irrelevant here). */
const company = (fields: Partial<CompanyView>): CompanyView => ({
  xh_href: "/xhandler/default/api/v1/companies/c1/",
  prn: "prn:xhandler.company:c1",
  xh_created: "2026-11-01T10:00:00Z",
  xh_last_updated: "2026-11-01T10:00:00Z",
  ...fields,
});

describe("company settings", () => {
  it("starts from the company, its email texts included", () => {
    const values = settingsDefaults(
      company({
        nombre_comercial: "Bodega",
        pdf_format: "ticket80",
        email_on_accept: true,
        email_subject: "Su comprobante",
        email_body: "Gracias por su compra.",
      }),
    );
    expect(values).toMatchObject({
      nombre_comercial: "Bodega",
      pdf_format: "ticket80",
      email_on_accept: true,
      email_subject: "Su comprobante",
      email_body: "Gracias por su compra.",
    });
    expect(settingsDefaults(company({}))).toMatchObject({
      email_subject: "",
      email_body: "",
    });
    expect(settingsDefaults(company({ pdf_format: "letter" })).pdf_format).toBe(
      "a4",
    );
  });

  it("sends only the changed fields", () => {
    const values = {
      ...settingsDefaults(company({})),
      email: "ventas@bodega.pe",
      email_subject: "",
    };
    expect(
      settingsChanges({ values, dirty: { email: true, email_subject: true } }),
    ).toEqual({ email: "ventas@bodega.pe", email_subject: "" });
    expect(settingsChanges({ values, dirty: {} })).toEqual({});
  });

  it("starts from the company's Libro de Reclamaciones", () => {
    expect(
      settingsDefaults(
        company({
          libro_reclamaciones_url: "https://bodega.pe/reclamos",
        }),
      ).libro_reclamaciones_url,
    ).toBe("https://bodega.pe/reclamos");
    expect(settingsDefaults(company({})).libro_reclamaciones_url).toBe("");
  });

  it("sends the Libro de Reclamaciones when changed, blank to remove it", () => {
    const values = {
      ...settingsDefaults(company({})),
      libro_reclamaciones_url: "",
    };
    expect(
      settingsChanges({ values, dirty: { libro_reclamaciones_url: true } }),
    ).toEqual({ libro_reclamaciones_url: "" });
    expect(settingsChanges({ values, dirty: {} })).toEqual({});
  });

  it("accepts only an https Libro de Reclamaciones, or none", () => {
    const valid = (url: string) =>
      companySettingsSchema.isValidSync({
        ...settingsDefaults(company({})),
        libro_reclamaciones_url: url,
      });
    expect(valid("")).toBe(true);
    expect(valid("https://bodega.pe/reclamos")).toBe(true);
    expect(valid("http://bodega.pe/reclamos")).toBe(false);
    expect(valid("bodega.pe/reclamos")).toBe(false);
  });
});
