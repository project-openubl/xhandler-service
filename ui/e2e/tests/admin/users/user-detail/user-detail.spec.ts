import { readFixtures } from "@support/helpers/domains";
import { E2E_USERNAME } from "@support/helpers/auth";
import { expect, test } from "@support/fixtures";
import { RoleAssignmentsTab, UsersPage } from "@support/pom/adminPages";

/**
 * USR-DET-01 · Detail page and tabs
 *
 * Summary: A user's page shows the username as its heading with a "Grupos (n)" tab and a "Roles (n)" tab kept in the address.
 *
 * When I open my user from the list
 * Then the heading is my username and the tabs are "Grupos (n)" and "Roles (n)"
 * When I open "Roles"
 * Then the address keeps the tab and the roles table shows
 */
test(
  'A user\'s page shows the username as its heading with a "Grupos (n)" tab and a "Roles (n)" tab kept in the address.',
  {
    tag: "@USR-DET-01",
    annotation: { type: "spec", description: "e2e/specs/users.md#USR-DET-01" },
  },
  async ({ page }) => {
    const users = new UsersPage(page);
    await users.goto();
    await page.getByPlaceholder("Filtrar por usuario").fill(E2E_USERNAME);
    await users.row(E2E_USERNAME).getByRole("link").click();

    await expect(
      page.getByRole("heading", { level: 1, name: E2E_USERNAME }),
    ).toBeVisible();
    await expect(
      page.getByRole("tab", { name: /^Grupos \(\d+\)$/ }),
    ).toBeVisible();
    await page.getByRole("tab", { name: /^Roles \(\d+\)$/ }).click();
    await expect(page).toHaveURL(/pestana=roles/);
    await expect(
      page.getByRole("grid", { name: "Tabla de roles asignados" }),
    ).toBeVisible();
  },
);

/**
 * USR-ROL-01 · Assign and remove a domain role
 *
 * Summary: Assigning a role on a domain from a user's Roles tab lists it with the domain's link, and removing it takes it away.
 *
 * Seed: the domain auth.setup prepared
 *
 * Given my user's "Roles" tab
 * When I choose "Asignar rol", pick "Sobre los objetos de un dominio" and the domain, select "xhandler.company_viewer"
 * and press "Asignar (1)"
 * Then a success toast "Se agregó 1 rol al usuario <me> en el dominio <domain>" shows
 * And the row shows the role with a link to the domain
 * When I choose "Quitar" on it and confirm
 * Then the row is gone
 */
test(
  "Assigning a role on a domain from a user's Roles tab lists it with the domain's link, and removing it takes it away.",
  {
    tag: "@USR-ROL-01",
    annotation: { type: "spec", description: "e2e/specs/users.md#USR-ROL-01" },
  },
  async ({ page }) => {
    const fixtures = readFixtures();
    test.skip(!fixtures, "auth.setup prepared no domain");
    const domain = fixtures!.domain;

    const users = new UsersPage(page);
    await users.goto();
    await page.getByPlaceholder("Filtrar por usuario").fill(E2E_USERNAME);
    await users.row(E2E_USERNAME).getByRole("link").click();
    await page.getByRole("tab", { name: "Roles" }).click();

    const roles = new RoleAssignmentsTab(page);
    const assigned = { role: "xhandler.company_viewer", scope: domain };
    // A rerun after a failed one starts clean
    if ((await roles.row(assigned).count()) > 0) await roles.remove(assigned);

    await roles.assign({
      filter: "company_viewer",
      roles: [assigned.role],
      domain,
    });
    await expect(
      page.getByText(
        `Se agregó 1 rol al usuario ${E2E_USERNAME} en el dominio ${domain}`,
      ),
    ).toBeVisible();
    await expect(roles.row(assigned)).toBeVisible();
    await expect(
      roles.row(assigned).getByRole("link", { name: domain }),
    ).toBeVisible();

    await roles.remove(assigned);
    await expect(roles.row(assigned)).toHaveCount(0);
  },
);
