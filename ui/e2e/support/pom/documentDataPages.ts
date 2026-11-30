import { expect, type Page } from "@playwright/test";

import { DataViewList } from "./DataViewList";
import { CompaniesPage, DomainsPage } from "./pages";

/** Page objects of the documents and data screens (U1b). */

/** The first company of the first domain as `{ domain, companyId }`, or undefined. */
export const firstCompany = async (
  page: Page,
): Promise<{ domain: string; companyId: string } | undefined> => {
  const domain = await new DomainsPage(page).firstDomain();
  if (!domain) return undefined;
  const companies = new CompaniesPage(page);
  await companies.goto(domain);
  await companies.expectLoaded();
  // Count only once the table settled: while loading it has no link either.
  await expect(
    companies.firstRowOrEmpty("Este dominio aún no tiene empresas"),
  ).toBeVisible();
  const companyLink = companies.table.getByRole("link").first();
  if ((await companyLink.count()) === 0) return undefined;
  const match = (await companyLink.getAttribute("href"))?.match(
    /\/dominios\/([^/]+)\/empresas\/([^/?]+)/,
  );
  return match ? { domain: match[1], companyId: match[2] } : undefined;
};

export class DocumentsPage extends DataViewList {
  constructor(page: Page) {
    super(page, "Comprobantes", "Tabla de comprobantes");
  }

  async goto(domain: string) {
    await this.page.goto(`/dominios/${domain}/documentos`);
  }
}

export class ReceptionsPage extends DataViewList {
  constructor(page: Page) {
    super(page, "Recepciones", "Tabla de recepciones");
  }

  async goto({ domain, companyId }: { domain: string; companyId: string }) {
    await this.page.goto(
      `/dominios/${domain}/empresas/${companyId}/recepciones`,
    );
  }
}

export class ReportsPage extends DataViewList {
  constructor(page: Page) {
    super(page, "Reportes", "Tabla de reportes");
  }

  async goto({ domain, companyId }: { domain: string; companyId: string }) {
    await this.page.goto(`/dominios/${domain}/empresas/${companyId}/reportes`);
  }
}

export class AdapterTokensPage extends DataViewList {
  constructor(page: Page) {
    super(page, "Tokens de adaptadores", "Tabla de tokens de adaptadores");
  }

  async goto({ domain, companyId }: { domain: string; companyId: string }) {
    await this.page.goto(
      `/dominios/${domain}/empresas/${companyId}/adaptadores`,
    );
  }
}

export class ExportsPage extends DataViewList {
  constructor(page: Page) {
    super(page, "Exportaciones", "Tabla de exportaciones");
  }

  async goto(domain: string) {
    await this.page.goto(`/dominios/${domain}/exportaciones`);
  }
}

export class EmailSettingsPage extends DataViewList {
  constructor(page: Page) {
    super(page, "Correo", "Tabla de dominios de correo");
  }

  readonly suppressions = this.page.getByRole("grid", {
    name: "Tabla de direcciones suprimidas",
  });

  async goto(domain: string) {
    await this.page.goto(`/dominios/${domain}/correo`);
  }
}
