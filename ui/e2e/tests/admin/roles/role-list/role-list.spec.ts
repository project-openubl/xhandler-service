import { expect, test } from "@support/fixtures";
import { RolesPage } from "@support/pom/adminPages";

/**
 * ROL-LIST-01 · Locked roles
 *
 * Summary: Filtering by "Bloqueados" lists xhandler's locked roles, whose "Editar" and "Eliminar" are disabled.
 *
 * When I open "Roles" and filter "Tipo" by "Bloqueados"
 * Then the address carries the filter and "xhandler.domain_owner" shows the "Bloqueado" label
 * When I open its actions
 * Then "Editar" and "Eliminar" are disabled
 */
test(
  'Filtering by "Bloqueados" lists xhandler\'s locked roles, whose "Editar" and "Eliminar" are disabled.',
  {
    tag: "@ROL-LIST-01",
    annotation: { type: "spec", description: "e2e/specs/roles.md#ROL-LIST-01" },
  },
  async ({ page }) => {
    const roles = new RolesPage(page);
    await roles.goto();
    await roles.expectLoaded();
    await roles.chooseFilter("Nombre", "Tipo");
    await page.getByRole("button", { name: "Filtrar por tipo" }).click();
    await page.getByRole("option", { name: "Bloqueados" }).click();
    await expect(page).toHaveURL(/bloqueado=si/);
    const owner = roles.row("xhandler.domain_owner");
    await expect(owner).toContainText("Bloqueado");

    await roles.openRowMenu("xhandler.domain_owner");
    await expect(
      page.getByRole("menuitem", { name: "Editar" }),
    ).toHaveAttribute("aria-disabled", "true");
    await expect(
      page.getByRole("menuitem", { name: "Eliminar" }),
    ).toHaveAttribute("aria-disabled", "true");
  },
);

/**
 * ROL-CRUD-01 · Create, edit and delete a role
 *
 * Summary: A role is created with permissions picked from the catalog, edited to hold one more, and deleted.
 *
 * When I choose "Nuevo rol", enter a random name and press "Crear" without permissions
 * Then "Elige al menos un permiso." shows
 * When I search "emitir", check "xhandler.emit_document" and press "Crear"
 * Then the role is listed as "Propio"
 * When I edit it and also check "xhandler.view_document"
 * Then it holds 2 permissions
 * When I delete it and confirm "¿Eliminar el rol?"
 * Then it is no longer listed
 */
test(
  "A role is created with permissions picked from the catalog, edited to hold one more, and deleted.",
  {
    tag: "@ROL-CRUD-01",
    annotation: { type: "spec", description: "e2e/specs/roles.md#ROL-CRUD-01" },
  },
  async ({ page }) => {
    const name = `e2e.rol-${crypto.randomUUID().slice(0, 8)}`;
    const roles = new RolesPage(page);
    await roles.goto();

    await page.getByRole("button", { name: "Nuevo rol" }).click();
    const create = page.getByRole("dialog", { name: "Nuevo rol" });
    await create.getByRole("textbox", { name: "Nombre" }).fill(name);
    await create.getByRole("button", { name: "Crear" }).click();
    await expect(create.getByText("Elige al menos un permiso.")).toBeVisible();
    await create
      .getByRole("textbox", { name: "Buscar permiso" })
      .fill("emitir");
    await create
      .getByRole("checkbox", { name: "xhandler.emit_document" })
      .check();
    await create.getByRole("button", { name: "Crear" }).click();
    await expect(create).toBeHidden();

    await page.getByPlaceholder("Filtrar por nombre").fill(name);
    await expect(roles.row(name)).toContainText("Propio");
    await roles.openRowMenu(name);
    await page.getByRole("menuitem", { name: "Editar" }).click();
    const edit = page.getByRole("dialog", { name: "Editar rol" });
    await edit
      .getByRole("checkbox", { name: "xhandler.view_document" })
      .check();
    await edit.getByRole("button", { name: "Guardar" }).click();
    await expect(edit).toBeHidden();
    await expect(roles.row(name)).toContainText("2");

    await roles.openRowMenu(name);
    await page.getByRole("menuitem", { name: "Eliminar" }).click();
    const confirm = page.getByRole("dialog", { name: "¿Eliminar el rol?" });
    await confirm.getByRole("button", { name: "Eliminar" }).click();
    await expect(confirm).toBeHidden();
    await expect(roles.row(name)).toHaveCount(0);
  },
);
