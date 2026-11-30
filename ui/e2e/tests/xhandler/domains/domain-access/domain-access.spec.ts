import { E2E_USERNAME } from "@support/helpers/auth";
import { readFixtures } from "@support/helpers/domains";
import { expect, test } from "@support/fixtures";
import { GroupsPage, pickOption } from "@support/pom/adminPages";
import { DomainAccessPage } from "@support/pom/domainAdminPages";

const fixtureDomain = () => {
  const fixtures = readFixtures();
  test.skip(!fixtures, "auth.setup prepared no domain");
  return fixtures!.domain;
};

/**
 * ACC-01 · The owner is listed
 *
 * Summary: A domain's Acceso page lists the role "xhandler.domain_owner" held by the user who created the domain.
 *
 * Seed: the domain auth.setup prepared
 *
 * When I open "Acceso" of my domain
 * Then the "xhandler.domain_owner" row lists my username among its users
 */
test(
  'A domain\'s Acceso page lists the role "xhandler.domain_owner" held by the user who created the domain.',
  {
    tag: "@ACC-01",
    annotation: {
      type: "spec",
      description: "e2e/specs/domain-access.md#ACC-01",
    },
  },
  async ({ page }) => {
    const domain = fixtureDomain();
    const access = new DomainAccessPage(page);
    await access.goto(domain);
    await access.expectLoaded();
    // The e2e user signed the domain up: they hold its owner role
    await expect(access.row("xhandler.domain_owner")).toContainText(
      E2E_USERNAME,
    );
  },
);

/**
 * ACC-02 · Assign a role to a group, then remove it
 *
 * Summary: A role is given on the domain to a group found by its exact name, and taken from it with the group's label.
 *
 * Seed: a new group
 *
 * When I choose "Asignar rol", pick "xhandler.domain_viewer", type the group's exact name and press
 * Enter
 * Then the group shows as a chip
 * When I press "Asignar"
 * Then the "xhandler.domain_viewer" row lists the group
 * When I remove the group from that row and confirm "¿Quitar el rol?"
 * Then the group is no longer listed
 */
test(
  "A role is given on the domain to a group found by its exact name, and taken from it with the group's label.",
  {
    tag: "@ACC-02",
    annotation: {
      type: "spec",
      description: "e2e/specs/domain-access.md#ACC-02",
    },
  },
  async ({ page }) => {
    const domain = fixtureDomain();
    const group = `e2e-grupo-${crypto.randomUUID().slice(0, 8)}`;
    const groups = new GroupsPage(page);
    await groups.goto();
    await groups.create(group);

    const access = new DomainAccessPage(page);
    await access.goto(domain);
    await access.expectLoaded();
    await page.getByRole("button", { name: "Asignar rol" }).click();
    const dialog = page.getByRole("dialog", { name: "Asignar rol" });
    await pickOption({ page, label: "Rol", value: "xhandler.domain_viewer" });
    const lookup = dialog.getByRole("textbox", {
      name: "Usuario, correo o grupo",
    });
    await lookup.fill(group);
    await lookup.press("Enter");
    await expect(
      dialog.getByRole("button", { name: `Quitar el grupo ${group}` }),
    ).toBeVisible();
    await dialog.getByRole("button", { name: "Asignar", exact: true }).click();
    await expect(dialog).toBeHidden();

    const row = access.row("xhandler.domain_viewer");
    await expect(row).toContainText(group);
    await row
      .getByRole("button", {
        name: `Quitar xhandler.domain_viewer al grupo ${group}`,
      })
      .click();
    const confirm = page.getByRole("dialog", { name: "¿Quitar el rol?" });
    await confirm.getByRole("button", { name: "Quitar", exact: true }).click();
    await expect(confirm).toBeHidden();
    await expect(access.table.getByText(group)).toHaveCount(0);
  },
);

/**
 * ACC-03 · An unknown name
 *
 * Summary: Looking up a name nobody has says so, and assigning without a role or anyone shows both field errors.
 *
 * When I choose "Asignar rol", type a name nobody has and press "Buscar"
 * Then "No se encontró ningún usuario ni grupo «<name>»." shows
 * When I press "Asignar"
 * Then "Elige un rol." and "Agrega al menos un usuario o grupo." show
 */
test(
  "Looking up a name nobody has says so, and assigning without a role or anyone shows both field errors.",
  {
    tag: "@ACC-03",
    annotation: {
      type: "spec",
      description: "e2e/specs/domain-access.md#ACC-03",
    },
  },
  async ({ page }) => {
    const domain = fixtureDomain();
    const access = new DomainAccessPage(page);
    await access.goto(domain);
    await page.getByRole("button", { name: "Asignar rol" }).click();
    const dialog = page.getByRole("dialog", { name: "Asignar rol" });
    await dialog
      .getByRole("textbox", { name: "Usuario, correo o grupo" })
      .fill("nadie-se-llama-asi");
    await dialog.getByRole("button", { name: "Buscar" }).click();
    await expect(
      dialog.getByText(
        "No se encontró ningún usuario ni grupo «nadie-se-llama-asi».",
      ),
    ).toBeVisible();
    await dialog.getByRole("button", { name: "Asignar", exact: true }).click();
    await expect(dialog.getByText("Elige un rol.")).toBeVisible();
    await expect(
      dialog.getByText("Agrega al menos un usuario o grupo."),
    ).toBeVisible();
  },
);
