import type { Page } from "@playwright/test";

import { DataViewList } from "./DataViewList";

/** Page objects of the domain administration screens (U1a). */

export class DomainAccessPage extends DataViewList {
  constructor(page: Page) {
    super(page, "Acceso", "Tabla de roles del dominio");
  }

  async goto(domain: string) {
    await this.page.goto(`/dominios/${domain}/acceso`);
  }

  /** The row of a role held on the domain. */
  row(role: string) {
    return this.rows().filter({
      has: this.page.getByRole("gridcell", { name: role, exact: true }),
    });
  }
}

export class WebhooksPage extends DataViewList {
  constructor(page: Page) {
    super(page, "Webhooks", "Tabla de webhooks");
  }

  async goto(domain: string) {
    await this.page.goto(`/dominios/${domain}/webhooks`);
  }
}

export class NotificationsPage extends DataViewList {
  constructor(page: Page) {
    super(page, "Notificaciones", "Tabla de notificaciones");
  }

  async goto(domain: string) {
    await this.page.goto(`/dominios/${domain}/notificaciones`);
  }
}

export class NotificationPreferencesPage extends DataViewList {
  constructor(page: Page) {
    super(
      page,
      "Preferencias de notificación",
      "Tabla de preferencias de notificación",
    );
  }

  async goto(domain: string) {
    await this.page.goto(`/dominios/${domain}/notificaciones/preferencias`);
  }
}

export class ServiceStatusPage extends DataViewList {
  constructor(page: Page) {
    super(page, "Estado del servicio", "Tabla de colas");
  }

  async goto() {
    await this.page.goto("/estado");
  }
}

/** A random, well-formed RUC (20 + 9 digits), so runs never collide on a shared stack. */
export const randomRuc = (): string =>
  `20${String(Math.floor(Math.random() * 1e9)).padStart(9, "0")}`;
