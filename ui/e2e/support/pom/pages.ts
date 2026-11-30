import { expect, type Page } from "@playwright/test";

import { readFixtures } from "../helpers/domains";
import { DataViewList } from "./DataViewList";

export class ContribuyentesPage extends DataViewList {
  constructor(page: Page) {
    super(page, "Contribuyentes", "Tabla de contribuyentes");
  }

  async goto() {
    await this.page.goto("/padron/contribuyentes");
  }
}

export class VersionsPage extends DataViewList {
  constructor(page: Page) {
    super(page, "Versiones del padrón", "Tabla de versiones del padrón");
  }

  async goto() {
    await this.page.goto("/padron/versiones");
  }
}

export class DomainsPage extends DataViewList {
  constructor(page: Page) {
    super(page, "Dominios", "Tabla de dominios");
  }

  async goto() {
    await this.page.goto("/dominios");
  }

  /** The first domain's name from its link, or undefined when the user has none. */
  async firstDomain(): Promise<string | undefined> {
    await this.goto();
    await this.expectLoaded();
    // Count only once the table settled: while loading it has no link either.
    await expect(
      this.firstRowOrEmpty("Aún no perteneces a ningún dominio"),
    ).toBeVisible();
    // The domain the setup prepared (the list sorts by name, so its first row may be another)
    const prepared = readFixtures()?.domain;
    if (prepared) return prepared;
    const link = this.table.getByRole("link").first();
    if ((await link.count()) === 0) return undefined;
    const href = await link.getAttribute("href");
    return href?.match(/\/dominios\/([^/]+)/)?.[1];
  }
}

export class CompaniesPage extends DataViewList {
  constructor(page: Page) {
    super(page, "Empresas", "Tabla de empresas");
  }

  async goto(domain: string) {
    await this.page.goto(`/dominios/${domain}/empresas`);
  }
}

export class JobsPage extends DataViewList {
  constructor(page: Page) {
    super(page, "Trabajos", "Tabla de trabajos");
  }

  async goto(domain: string) {
    await this.page.goto(`/dominios/${domain}/trabajos`);
  }
}
