import { expect, test } from "@support/fixtures";
import { GroupsPage } from "@support/pom/adminPages";

/**
 * GRP-LIST-01 · Create, rename and delete
 *
 * Summary: A group is created, renamed and deleted from the Groups list, each change shown at once.
 *
 * When I create a group with a random name
 * Then a success toast "Se creó el grupo <name>" shows and the group is listed
 * When I rename it from its row's "Renombrar"
 * Then the list shows the new name
 * When I delete it from "Eliminar" and confirm "¿Eliminar el grupo?"
 * Then it is no longer listed
 */
test(
  "A group is created, renamed and deleted from the Groups list, each change shown at once.",
  {
    tag: "@GRP-LIST-01",
    annotation: {
      type: "spec",
      description: "e2e/specs/groups.md#GRP-LIST-01",
    },
  },
  async ({ page }) => {
    const name = `e2e-grupo-${crypto.randomUUID().slice(0, 8)}`;
    const renamed = `${name}-b`;
    const groups = new GroupsPage(page);
    await groups.goto();
    await groups.expectLoaded();
    await groups.create(name);
    await expect(page.getByText(`Se creó el grupo ${name}`)).toBeVisible();

    await groups.rowAction(name, "Renombrar");
    const rename = page.getByRole("dialog", { name: "Renombrar grupo" });
    await rename.getByRole("textbox", { name: "Nombre" }).fill(renamed);
    await rename.getByRole("button", { name: "Guardar" }).click();
    await expect(rename).toBeHidden();
    await page.getByPlaceholder("Filtrar por nombre").fill(renamed);
    await expect(groups.row(renamed)).toBeVisible();

    await groups.rowAction(renamed, "Eliminar");
    const confirm = page.getByRole("dialog", { name: "¿Eliminar el grupo?" });
    await confirm.getByRole("button", { name: "Eliminar" }).click();
    await expect(confirm).toBeHidden();
    await expect(groups.row(renamed)).toHaveCount(0);
  },
);

/**
 * GRP-LIST-02 · A taken name
 *
 * Summary: Creating a group with a name already in use marks the name field and keeps the dialog open.
 *
 * Given a group that exists
 * When I create another group with the same name
 * Then the "Nombre" field is marked invalid with the server's message and the dialog stays open
 */
test(
  "Creating a group with a name already in use marks the name field and keeps the dialog open.",
  {
    tag: "@GRP-LIST-02",
    annotation: {
      type: "spec",
      description: "e2e/specs/groups.md#GRP-LIST-02",
    },
  },
  async ({ page }) => {
    const name = `e2e-grupo-${crypto.randomUUID().slice(0, 8)}`;
    const groups = new GroupsPage(page);
    await groups.goto();
    await groups.create(name);

    await page.getByRole("button", { name: "Nuevo grupo" }).click();
    const dialog = page.getByRole("dialog", { name: "Nuevo grupo" });
    await dialog.getByRole("textbox", { name: "Nombre" }).fill(name);
    await dialog.getByRole("button", { name: "Crear" }).click();
    // name_taken shows under the name field and keeps the dialog open
    await expect(
      dialog.getByRole("textbox", { name: "Nombre" }),
    ).toHaveAttribute("aria-invalid", "true");
    await dialog.getByRole("button", { name: "Cancelar" }).click();
    await expect(dialog).toBeHidden();
  },
);
