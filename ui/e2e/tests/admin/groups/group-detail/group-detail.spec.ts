import { E2E_USERNAME } from "@support/helpers/auth";
import { expect, test } from "@support/fixtures";
import { GroupsPage, RoleAssignmentsTab } from "@support/pom/adminPages";

/**
 * GRP-USR-01 · Add and remove a user
 *
 * Summary: A user is added to a group by their exact username and removed from it; an unknown username is an in-form error.
 *
 * Seed: a new group
 *
 * Given the group's "Usuarios" tab
 * When I choose "Agregar usuario" and enter a username nobody has
 * Then the in-form error "No se pudo agregar a <username>" shows
 * When I enter my username instead
 * Then the dialog closes and I am listed
 * When I choose "Quitar" on my row and confirm "¿Quitar del grupo?"
 * Then I am no longer listed
 */
test(
  "A user is added to a group by their exact username and removed from it; an unknown username is an in-form error.",
  {
    tag: "@GRP-USR-01",
    annotation: { type: "spec", description: "e2e/specs/groups.md#GRP-USR-01" },
  },
  async ({ page }) => {
    const name = `e2e-grupo-${crypto.randomUUID().slice(0, 8)}`;
    const groups = new GroupsPage(page);
    await groups.goto();
    await groups.create(name);
    await groups.row(name).getByRole("link").click();
    await expect(page.getByRole("heading", { level: 1, name })).toBeVisible();

    const users = page.getByRole("grid", {
      name: "Tabla de usuarios del grupo",
    });
    await page.getByRole("button", { name: "Agregar usuario" }).click();
    const dialog = page.getByRole("dialog", { name: "Agregar usuario" });
    await dialog
      .getByRole("textbox", { name: "Usuario" })
      .fill("nadie-se-llama-asi");
    await dialog.getByRole("button", { name: "Agregar" }).click();
    await expect(
      dialog.getByText("No se pudo agregar a nadie-se-llama-asi"),
    ).toBeVisible();

    await dialog.getByRole("textbox", { name: "Usuario" }).fill(E2E_USERNAME);
    await dialog.getByRole("button", { name: "Agregar" }).click();
    await expect(dialog).toBeHidden();
    const row = users.getByRole("row").filter({ hasText: E2E_USERNAME });
    await expect(row).toBeVisible();

    await row.getByRole("button", { name: "Kebab toggle" }).click();
    await page.getByRole("menuitem", { name: "Quitar" }).click();
    const confirm = page.getByRole("dialog", { name: "¿Quitar del grupo?" });
    await confirm.getByRole("button", { name: "Quitar", exact: true }).click();
    await expect(confirm).toBeHidden();
    await expect(row).toHaveCount(0);
  },
);

/**
 * GRP-ROL-01 · Assign and remove a global role
 *
 * Summary: A global role assigned to a group from its Roles tab is listed as "Global" and can be removed.
 *
 * Seed: a new group
 *
 * Given the group's "Roles" tab
 * When I assign "xhandler.iam_viewer" globally
 * Then the row shows the role with the scope "Global"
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
    await page.getByRole("tab", { name: "Roles" }).click();

    const roles = new RoleAssignmentsTab(page);
    const assigned = { role: "xhandler.iam_viewer", scope: "Global" };
    await roles.assign({ filter: "iam_viewer", roles: [assigned.role] });
    await expect(roles.row(assigned)).toBeVisible();
    await roles.remove(assigned);
    await expect(roles.row(assigned)).toHaveCount(0);
  },
);
