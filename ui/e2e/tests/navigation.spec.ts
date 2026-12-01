import { expect, test } from "@support/fixtures";
import { authenticate, E2E_USERNAME } from "@support/helpers/auth";
import { SEARCHPE_ENABLED } from "@support/helpers/services";

test.describe("app shell", () => {
  test("groups the sidebar as Pulp does, in Spanish", async ({ page }) => {
    await page.goto("/");
    const nav = page.getByRole("navigation", { name: "Navegación" });

    await expect(nav.getByRole("link", { name: "Inicio" })).toBeVisible();
    for (const group of [
      "Gestión del sistema",
      "Gestión de comprobantes",
      "Monitoreo",
      "Cuenta",
    ]) {
      await expect(nav.getByRole("button", { name: group })).toBeVisible();
    }
    // Only the current group starts open; Dominios is listed once
    await nav.getByRole("button", { name: "Gestión del sistema" }).click();
    await expect(
      nav.getByRole("link", { name: "Dominios", exact: true }),
    ).toHaveCount(1);
    if (SEARCHPE_ENABLED) {
      await nav.getByRole("button", { name: "Padrón RUC" }).click();
      await expect(
        nav.getByRole("link", { name: "Consulta RUC" }),
      ).toBeVisible();
    } else {
      await expect(
        nav.getByRole("button", { name: "Padrón RUC" }),
      ).not.toBeVisible();
    }
  });

  test("opens the group of the page it lands on", async ({
    page,
    domainsPage,
  }) => {
    const domain = await domainsPage.firstDomain();
    test.skip(!domain, "the e2e user belongs to no domain");
    await page.goto(`/dominios/${domain}/trabajos`);
    const nav = page.getByRole("navigation", { name: "Navegación" });
    await expect(nav.getByRole("link", { name: "Trabajos" })).toBeVisible();
    await expect(
      nav.getByRole("link", { name: "Estado del servicio" }),
    ).toBeVisible();
  });

  test("an unknown page is a 404", async ({ page }) => {
    await page.goto("/no-existe");
    await expect(
      page.getByRole("heading", { name: "404: La página no existe" }),
    ).toBeVisible();
  });

  test.describe("with a session of its own", () => {
    // Logging out ends the Keycloak session; the saved one is shared by every other spec.
    test.use({ storageState: { cookies: [], origins: [] } });

    test("logs out from the user menu", async ({ page }) => {
      await authenticate(page);
      await page
        .getByRole("button", { name: new RegExp(E2E_USERNAME, "i") })
        .click();
      await page.getByRole("menuitem", { name: "Cerrar sesión" }).click();
      // A public page: no new login starts by itself (ADR 0003)...
      await expect(
        page.getByRole("heading", { name: "Sesión cerrada" }),
      ).toBeVisible();
      // ...and signing in again asks for the password: the Keycloak session ended.
      await page.getByRole("button", { name: "Iniciar sesión" }).click();
      await expect(
        page.getByRole("textbox", { name: /username|usuario/i }),
      ).toBeVisible();
    });
  });
});
