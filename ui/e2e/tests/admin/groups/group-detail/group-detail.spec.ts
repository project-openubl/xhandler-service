import { E2E_USERNAME } from "@support/helpers/auth";
import { expect, test } from "@support/fixtures";
import { GroupsPage, RoleAssignmentsTab } from "@support/pom/adminPages";

/**
 * GRP-USR-02 · Pick users to add, then remove one
 *
 * Summary: Users are picked from a filterable list to join a group, members can't be picked twice, the tab counts them, and a member is removed.
 *
 * Seed: a new group
 *
 * Given the group's "Usuarios (0)" tab
 * When I choose "Agregar usuarios", filter by my username, select my row and press "Agregar (1)"
 * Then a success toast "Se agregó 1 usuario al grupo <name>" shows, the dialog closes, I am listed and the tab reads "Usuarios (1)"
 * When I open "Agregar usuarios" again and filter by my username
 * Then my row can't be selected
 * When I close it, choose "Quitar" on my row and confirm "¿Quitar del grupo?"
 * Then I am no longer listed and the tab reads "Usuarios (0)"
 */
test(
  "Users are picked from a filterable list to join a group, members can't be picked twice, the tab counts them, and a member is removed.",
  {
    tag: "@GRP-USR-02",
    annotation: { type: "spec", description: "e2e/specs/groups.md#GRP-USR-02" },
  },
  async ({ page }) => {
    const name = `e2e-grupo-${crypto.randomUUID().slice(0, 8)}`;
    const groups = new GroupsPage(page);
    await groups.goto();
    await groups.create(name);
    await groups.row(name).getByRole("link").click();
    await expect(page.getByRole("heading", { level: 1, name })).toBeVisible();
    await expect(page.getByRole("tab", { name: "Usuarios (0)" })).toBeVisible();

    const users = page.getByRole("grid", {
      name: "Tabla de usuarios del grupo",
    });
    const dialog = page.getByRole("dialog", { name: "Agregar usuarios" });
    const myPickerRow = dialog
      .getByRole("grid", { name: "Tabla de usuarios para agregar" })
      .getByRole("row")
      .filter({
        has: page.getByRole("gridcell", { name: E2E_USERNAME, exact: true }),
      });
    const openPicker = async () => {
      await page.getByRole("button", { name: "Agregar usuarios" }).click();
      await dialog.getByPlaceholder("Filtrar por usuario").fill(E2E_USERNAME);
      await expect(myPickerRow).toBeVisible();
    };

    await openPicker();
    await myPickerRow.getByRole("checkbox").check();
    await dialog.getByRole("button", { name: "Agregar (1)" }).click();
    await expect(
      page.getByText(`Se agregó 1 usuario al grupo ${name}`),
    ).toBeVisible();
    await expect(dialog).toBeHidden();
    const row = users.getByRole("row").filter({ hasText: E2E_USERNAME });
    await expect(row).toBeVisible();
    await expect(page.getByRole("tab", { name: "Usuarios (1)" })).toBeVisible();

    await openPicker();
    await expect(myPickerRow.getByRole("checkbox")).toBeDisabled();
    await dialog.getByRole("button", { name: "Cancelar" }).click();
    await expect(dialog).toBeHidden();

    await row.getByRole("button", { name: "Kebab toggle" }).click();
    await page.getByRole("menuitem", { name: "Quitar" }).click();
    const confirm = page.getByRole("dialog", { name: "¿Quitar del grupo?" });
    await confirm.getByRole("button", { name: "Quitar", exact: true }).click();
    await expect(confirm).toBeHidden();
    await expect(row).toHaveCount(0);
    await expect(page.getByRole("tab", { name: "Usuarios (0)" })).toBeVisible();
  },
);

/**
 * GRP-ROL-01 · Assign and remove a global role
 *
 * Summary: A global role assigned to a group from its Roles tab is listed as "Global" and can be removed.
 *
 * Seed: a new group
 *
 * Given the group's "Roles (0)" tab
 * When I assign "xhandler.company_viewer" globally
 * Then the row shows the role with the scope "Global" and the tab reads "Roles (1)"
 * When I remove it
 * Then the row is gone
 */
test(
  'A global role assigned to a group from its Roles tab is listed as "Global" and can be removed.',
  {
    tag: "@GRP-ROL-01",
    annotation: { type: "spec", description: "e2e/specs/groups.md#GRP-ROL-01" },
  },
  async ({ page }) => {
    const name = `e2e-grupo-${crypto.randomUUID().slice(0, 8)}`;
    const groups = new GroupsPage(page);
    await groups.goto();
    await groups.create(name);
    await groups.row(name).getByRole("link").click();
    await page.getByRole("tab", { name: "Roles (0)" }).click();

    const roles = new RoleAssignmentsTab(page);
    const assigned = { role: "xhandler.company_viewer", scope: "Global" };
    await roles.assign({ filter: "company_viewer", roles: [assigned.role] });
    await expect(roles.row(assigned)).toBeVisible();
    await expect(page.getByRole("tab", { name: "Roles (1)" })).toBeVisible();
    await roles.remove(assigned);
    await expect(roles.row(assigned)).toHaveCount(0);
  },
);
