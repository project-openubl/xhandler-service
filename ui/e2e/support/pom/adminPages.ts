import { expect, type Locator, type Page } from "@playwright/test";

import { DataViewList } from "./DataViewList";

/** Page objects of Administración: users, groups and roles (ADR 0017). */

/**
 * Opens a row's kebab and picks `action`. A refetch (a debounced filter, a list invalidation) can
 * re-render the table while the menu is open, closing or detaching it: open the menu and pick again
 * until the pick lands.
 */
const rowAction = async ({
  page,
  row,
  action,
}: {
  page: Page;
  row: Locator;
  action: string;
}) => {
  await expect(async () => {
    await row.getByRole("button", { name: "Kebab toggle" }).click();
    await page
      .getByRole("menuitem", { name: action })
      .click({ timeout: 2_000 });
  }).toPass();
};

/**
 * Picks `value` in a `TypeaheadSelect` labelled `label`: types it in the menu's filter and takes
 * the option for it (a listed one, or the typed name itself, "Usar «…»").
 */
export const pickOption = async ({
  page,
  label,
  value,
}: {
  page: Page;
  label: string;
  value: string;
}) => {
  await page.getByRole("button", { name: label, exact: true }).click();
  await page.getByRole("textbox", { name: `${label}: filtrar` }).fill(value);
  // An option's name may carry its description after the label
  const escaped = value.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
  await page
    .getByRole("option", { name: new RegExp(`^(Usar «)?${escaped}(»)?`) })
    .first()
    .click();
};

export class UsersPage extends DataViewList {
  constructor(page: Page) {
    super(page, "Usuarios", "Tabla de usuarios");
  }

  async goto() {
    await this.page.goto("/administracion/usuarios");
  }

  row(username: string) {
    return this.rows().filter({
      has: this.page.getByRole("link", { name: username, exact: true }),
    });
  }

  async rowAction(username: string, action: string) {
    await rowAction({ page: this.page, row: this.row(username), action });
  }
}

export class GroupsPage extends DataViewList {
  constructor(page: Page) {
    super(page, "Grupos", "Tabla de grupos");
  }

  async goto() {
    await this.page.goto("/administracion/grupos");
  }

  row(name: string) {
    return this.rows().filter({
      has: this.page.getByRole("link", { name, exact: true }),
    });
  }

  async rowAction(name: string, action: string) {
    await rowAction({ page: this.page, row: this.row(name), action });
  }

  /** Creates a group through the UI and waits for it in the list. */
  async create(name: string) {
    await this.page.getByRole("button", { name: "Nuevo grupo" }).click();
    const dialog = this.page.getByRole("dialog", { name: "Nuevo grupo" });
    await dialog.getByRole("textbox", { name: "Nombre" }).fill(name);
    await dialog.getByRole("button", { name: "Crear" }).click();
    await expect(dialog).toBeHidden();
    await this.page.getByPlaceholder("Filtrar por nombre").fill(name);
    await expect(this.row(name)).toBeVisible();
  }
}

export class RolesPage extends DataViewList {
  constructor(page: Page) {
    super(page, "Roles", "Tabla de roles");
  }

  async goto() {
    await this.page.goto("/administracion/roles");
  }

  row(name: string) {
    return this.rows().filter({
      has: this.page.getByRole("gridcell", { name, exact: true }),
    });
  }

  async rowAction(name: string, action: string) {
    await rowAction({ page: this.page, row: this.row(name), action });
  }

  async openRowMenu(name: string) {
    const toggle = this.row(name).getByRole("button", { name: "Kebab toggle" });
    // A debounced filter can refetch and re-render the table right after the click, closing the
    // menu: open it again until it stays open.
    await expect(async () => {
      await toggle.click();
      await expect(this.page.getByRole("menu")).toBeVisible({ timeout: 1_000 });
    }).toPass();
  }
}

/** The roles tab of a user or group page (`RoleAssignmentsTab`). */
export class RoleAssignmentsTab {
  readonly table: Locator;

  constructor(readonly page: Page) {
    this.table = page.getByRole("grid", { name: "Tabla de roles asignados" });
  }

  row({ role, scope }: { role: string; scope: string }) {
    return this.table
      .locator("tbody")
      .getByRole("row")
      .filter({ hasText: role })
      .filter({ hasText: scope });
  }

  /** Assigns roles found by `filter`, globally or on `domain`. */
  async assign({
    filter,
    roles,
    domain,
  }: {
    filter: string;
    roles: string[];
    domain?: string;
  }) {
    await this.page.getByRole("button", { name: "Asignar rol" }).click();
    const dialog = this.page.getByRole("dialog", { name: "Asignar rol" });
    if (domain) {
      await dialog
        .getByRole("radio", { name: /Sobre los objetos de un dominio/ })
        .check();
      await pickOption({ page: this.page, label: "Dominio", value: domain });
    }
    await dialog.getByPlaceholder("Filtrar por nombre").fill(filter);
    const table = dialog.getByRole("grid", {
      name: "Tabla de roles para asignar",
    });
    for (const role of roles) {
      await table
        .getByRole("row")
        .filter({ hasText: role })
        .getByRole("checkbox")
        .check();
    }
    await dialog
      .getByRole("button", { name: `Asignar (${roles.length})` })
      .click();
    await expect(dialog).toBeHidden();
  }

  async remove({ role, scope }: { role: string; scope: string }) {
    await rowAction({
      page: this.page,
      row: this.row({ role, scope }),
      action: "Quitar",
    });
    const confirm = this.page.getByRole("dialog", { name: "¿Quitar el rol?" });
    await confirm.getByRole("button", { name: "Quitar", exact: true }).click();
    await expect(confirm).toBeHidden();
  }
}
