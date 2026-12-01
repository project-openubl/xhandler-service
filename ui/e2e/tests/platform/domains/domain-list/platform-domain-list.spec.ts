import { authenticateAs } from "@support/helpers/auth";
import { expect, test } from "@support/fixtures";
import { PlatformDomainsPage } from "@support/pom/platformPages";

test("platform admins list every domain and search them by name", async ({
  page,
}) => {
  const domains = new PlatformDomainsPage(page);
  await page.goto("/plataforma");
  await expect(page).toHaveURL(/\/plataforma\/dominios/);
  await domains.expectLoaded();
  await expect(
    page.getByRole("link", { name: "Todos los dominios" }),
  ).toBeVisible();

  // The setup signed the e2e user up: at least that domain exists.
  await expect(domains.rows().first()).toBeVisible();

  await page.getByPlaceholder("Filtrar por nombre").fill("Nadie se llama así");
  await expect(page).toHaveURL(/nombre=Nadie/);
  await expect(
    page.getByRole("heading", { name: "No se encontraron resultados" }),
  ).toBeVisible();
});

test("a user without platform-admin sees no Plataforma", async ({
  browser,
}) => {
  // carol has no platform role (hack/keycloak).
  const context = await browser.newContext({ storageState: undefined });
  const page = await context.newPage();
  await authenticateAs(page, { username: "carol", password: "carol" });

  await expect(page.getByRole("button", { name: "Plataforma" })).toHaveCount(0);
  await page.goto("/plataforma/dominios");
  await expect(
    page.getByRole("heading", { name: "403: Acceso denegado" }),
  ).toBeVisible();
  await context.close();
});
