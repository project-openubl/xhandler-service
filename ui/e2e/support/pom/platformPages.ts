import type { Page } from "@playwright/test";

import { DataViewList } from "./DataViewList";

/** Plataforma → Dominios (platform admins). */
export class PlatformDomainsPage extends DataViewList {
  constructor(page: Page) {
    super(
      page,
      "Dominios de la plataforma",
      "Tabla de dominios de la plataforma",
    );
  }

  async goto() {
    await this.page.goto("/plataforma/dominios");
  }
}
