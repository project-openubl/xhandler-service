import { expect, test } from "@support/fixtures";
import { randomRuc } from "@support/pom/domainAdminPages";

test("an unknown company is a 404 page", async ({ page, domainsPage }) => {
  const domain = await domainsPage.firstDomain();
  test.skip(!domain, "the e2e user belongs to no domain");

  await page.goto(
    `/dominios/${domain}/empresas/00000000-0000-0000-0000-000000000000`,
  );
  await expect(
    page.getByRole("heading", { name: "404: La página no existe" }),
  ).toBeVisible();
});

test("a foreign domain is a 404 too", async ({ page }) => {
  await page.goto(
    `/dominios/no-existe-${Date.now()}/empresas/00000000-0000-0000-0000-000000000000`,
  );
  await expect(
    page.getByRole("heading", { name: "404: La página no existe" }),
  ).toBeVisible();
});

test("shows a company's administration tabs", async ({
  page,
  domainsPage,
  companiesPage,
}) => {
  const domain = await domainsPage.firstDomain();
  test.skip(!domain, "the e2e user belongs to no domain");
  await companiesPage.goto(domain!);
  await companiesPage.expectLoaded();
  // The setup registered one when the domain had none.
  const firstCompany = companiesPage.table.getByRole("link").first();
  await firstCompany.click();

  await page.getByRole("tab", { name: "Series" }).click();
  await expect(page).toHaveURL(/pestana=series/);
  await expect(
    page.getByRole("grid", { name: "Tabla de series" }),
  ).toBeVisible();

  // Secrets are write-only: the table lists every kind, never a value.
  await page.getByRole("tab", { name: "Credenciales" }).click();
  const credentials = page.getByRole("grid", { name: "Tabla de credenciales" });
  await expect(credentials.getByText("Clave SOL")).toBeVisible();

  await page.getByRole("tab", { name: "Certificado" }).click();
  await expect(
    page.getByRole("heading", { name: "Certificado digital", exact: true }),
  ).toBeVisible();
});

test("creates a series, moves its next number forward and deactivates it", async ({
  page,
  domainsPage,
  companiesPage,
}) => {
  const domain = await domainsPage.firstDomain();
  test.skip(!domain, "the e2e user belongs to no domain");
  await companiesPage.goto(domain!);
  await companiesPage.expectLoaded();
  await companiesPage.table.getByRole("link").first().click();
  await page.getByRole("tab", { name: "Series" }).click();
  const series = page.getByRole("grid", { name: "Tabla de series" });
  await expect(series).toBeVisible();

  // A series of its own (the shared stack keeps the default ones untouched).
  const serie = `Z${Math.floor(Math.random() * 36 ** 3)
    .toString(36)
    .toUpperCase()
    .padStart(3, "0")}`;
  await page.getByRole("button", { name: "Nueva serie" }).click();
  await page.getByRole("textbox", { name: "Serie", exact: true }).fill(serie);
  await page.getByRole("button", { name: "Crear serie" }).click();
  const row = series.getByRole("row").filter({ hasText: serie });
  await expect(row).toBeVisible();

  // Numbers only move forward.
  await row.getByRole("button", { name: /acciones|kebab/i }).click();
  await page.getByRole("menuitem", { name: "Editar" }).click();
  const nextNumber = page.getByRole("textbox", {
    name: "Siguiente número",
    exact: true,
  });
  await nextNumber.fill("0");
  await page.getByRole("button", { name: "Guardar" }).click();
  await expect(
    page.getByText("El siguiente número no puede ser menor que 1"),
  ).toBeVisible();
  await nextNumber.fill("250");
  await page.getByRole("button", { name: "Guardar" }).click();
  await expect(row).toContainText("250");

  await row.getByRole("button", { name: /acciones|kebab/i }).click();
  await page.getByRole("menuitem", { name: "Desactivar" }).click();
  await page.getByRole("button", { name: "Desactivar serie" }).click();
  await expect(row).toContainText("Inactiva");

  await row.getByRole("button", { name: /acciones|kebab/i }).click();
  await page.getByRole("menuitem", { name: "Activar" }).click();
  await expect(row).not.toContainText("Inactiva");
});

test("deactivates, reactivates and deletes a company for good", async ({
  page,
  domainsPage,
}) => {
  const domain = await domainsPage.firstDomain();
  test.skip(!domain, "the e2e user belongs to no domain");

  // A company of its own, so the shared one keeps working for the other specs.
  const ruc = randomRuc();
  await page.goto(`/dominios/${domain}/empresas/nueva`);
  await page.getByRole("textbox", { name: "RUC" }).fill(ruc);
  await page
    .getByRole("textbox", { name: "Razón social" })
    .fill(`E2E ${ruc} SAC`);
  await page.getByRole("button", { name: "Registrar empresa" }).click();
  const refused = page.getByText("No se pudo registrar la empresa");
  const detail = page.getByLabel("Datos de la empresa");
  await expect(refused.or(detail)).toBeVisible();
  test.skip(
    await refused.isVisible(),
    "the domain reached its unverified-company limit",
  );

  await page.getByRole("button", { name: "Acciones" }).click();
  await page.getByRole("menuitem", { name: "Desactivar" }).click();
  await page.getByRole("button", { name: "Desactivar", exact: true }).click();
  await expect(detail).toContainText("Desactivada");

  await page.getByRole("button", { name: "Acciones" }).click();
  await page.getByRole("menuitem", { name: "Reactivar" }).click();
  await expect(detail).not.toContainText("Desactivada");

  // Deleting asks for the RUC typed.
  await page.getByRole("button", { name: "Acciones" }).click();
  await page.getByRole("menuitem", { name: "Eliminar" }).click();
  const confirm = page.getByRole("button", { name: "Eliminar", exact: true });
  await expect(confirm).toBeDisabled();
  await page.getByRole("dialog").getByRole("textbox").fill(ruc);
  await confirm.click();
  // Answered at once, as Pulp: a job deletes it, and it's gone from the list already
  await expect(page).toHaveURL(new RegExp(`/dominios/${domain}/empresas$`));
  await expect(
    page.getByText(`Se está eliminando la empresa ${ruc}`),
  ).toBeVisible();
  await expect(page.getByRole("link", { name: ruc })).toHaveCount(0);
});
