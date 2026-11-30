import { authenticateAs, E2E_USERNAME } from "@support/helpers/auth";
import { expect, test } from "@support/fixtures";
import { UsersPage } from "@support/pom/adminPages";

/**
 * USR-LIST-01 · List and filter
 *
 * Summary: The Users list explains that users come from Keycloak and filters them by username, kept in the address.
 *
 * When I open "Usuarios" from the "Administración" navigation
 * Then the heading is "Usuarios" and the page says "Los usuarios se crean en Keycloak; aparecen
 * aquí al iniciar sesión por primera vez."
 * When I type my username in "Filtrar por usuario"
 * Then the address carries the filter and my row shows the "Activo" label
 * When I filter by a username that matches nobody
 * Then "Ningún usuario coincide con los filtros" shows
 */
test(
  "The Users list explains that users come from Keycloak and filters them by username, kept in the address.",
  {
    tag: "@USR-LIST-01",
    annotation: { type: "spec", description: "e2e/specs/users.md#USR-LIST-01" },
  },
  async ({ page }) => {
    const users = new UsersPage(page);
    await page.goto("/");
    await page.getByRole("button", { name: "Administración" }).click();
    await page.getByRole("link", { name: "Usuarios" }).click();
    await expect(page).toHaveURL(/\/administracion\/usuarios/);
    await users.expectLoaded();
    await expect(
      page.getByText("Los usuarios se crean en Keycloak", { exact: false }),
    ).toBeVisible();

    await page.getByPlaceholder("Filtrar por usuario").fill(E2E_USERNAME);
    await expect(page).toHaveURL(new RegExp(`usuario=${E2E_USERNAME}`));
    await expect(users.row(E2E_USERNAME)).toContainText("Activo");

    await page
      .getByPlaceholder("Filtrar por usuario")
      .fill("nadie-se-llama-asi");
    await expect(
      page.getByRole("heading", {
        name: "Ningún usuario coincide con los filtros",
      }),
    ).toBeVisible();
  },
);

/**
 * USR-LIST-02 · Deactivating yourself
 *
 * Summary: Deactivating your own user is refused by the server and shown as a danger toast; the user stays active.
 *
 * When I choose "Desactivar" on my own row and confirm
 * Then a danger toast "No se pudo desactivar a <me>" shows the server's reason
 * And my row still shows "Activo"
 */
test(
  "Deactivating your own user is refused by the server and shown as a danger toast; the user stays active.",
  {
    tag: "@USR-LIST-02",
    annotation: { type: "spec", description: "e2e/specs/users.md#USR-LIST-02" },
  },
  async ({ page }) => {
    const users = new UsersPage(page);
    await users.goto();
    await page.getByPlaceholder("Filtrar por usuario").fill(E2E_USERNAME);
    await users.rowAction(E2E_USERNAME, "Desactivar");
    const confirm = page.getByRole("dialog", {
      name: "¿Desactivar al usuario?",
    });
    await confirm.getByRole("button", { name: "Desactivar" }).click();
    await expect(
      page.getByText(`No se pudo desactivar a ${E2E_USERNAME}`),
    ).toBeVisible();
    await confirm.getByRole("button", { name: "Cancelar" }).click();
    await expect(users.row(E2E_USERNAME)).toContainText("Activo");
  },
);

/**
 * USR-LIST-03 · No Administración without a global permission
 *
 * Summary: A user without any global identity permission sees no Administración section and gets "403: Acceso denegado" on its pages.
 *
 * Auth: second-user
 *
 * Given carol, who holds no global role
 * Then the navigation has no "Administración"
 * When she opens the users page by its address
 * Then "403: Acceso denegado" shows
 */
test(
  'A user without any global identity permission sees no Administración section and gets "403: Acceso denegado" on its pages.',
  {
    tag: "@USR-LIST-03",
    annotation: { type: "spec", description: "e2e/specs/users.md#USR-LIST-03" },
  },
  async ({ browser }) => {
    // carol holds no global role (hack/keycloak), so she sees no Administración.
    const context = await browser.newContext({ storageState: undefined });
    const page = await context.newPage();
    await authenticateAs(page, { username: "carol", password: "carol" });

    await expect(
      page.getByRole("button", { name: "Administración" }),
    ).toHaveCount(0);
    await page.goto("/administracion/usuarios");
    await expect(
      page.getByRole("heading", { name: "403: Acceso denegado" }),
    ).toBeVisible();
    await context.close();
  },
);
