import type { Page } from "@playwright/test";

import { DataViewList } from "./DataViewList";

/** Manual issuing: the domain's drafts (`/dominios/<t>/borradores`). */
export class DraftsPage extends DataViewList {
  constructor(page: Page) {
    super(page, "Emisión manual", "Tabla de borradores");
  }

  async goto(domain: string) {
    await this.page.goto(`/dominios/${domain}/borradores`);
  }
}
