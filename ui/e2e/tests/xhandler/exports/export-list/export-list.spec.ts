import { expect, test } from "@support/fixtures";
import { ExportsPage } from "@support/pom/documentDataPages";

// Exporters are pulpcore's (superuser only); the e2e user is a platform admin.
test("creates an exporter and lists it", async ({ page, domainsPage }) => {
  const domain = await domainsPage.firstDomain();
  test.skip(!domain, "the e2e user belongs to no domain");

  const exports = new ExportsPage(page);
  await exports.goto(domain!);
  await exports.expectLoaded();

  const name = `e2e-${Date.now()}`;
  await page.getByRole("button", { name: "Nuevo exportador" }).click();
  const dialog = page.getByRole("dialog", { name: "Nuevo exportador" });
  await dialog.getByRole("textbox", { name: "Nombre" }).fill(name);
  await dialog.getByRole("button", { name: "Crear" }).click();
  await expect(page.getByText(`Se creó el exportador ${name}`)).toBeVisible();
  await expect(
    page.getByRole("grid", { name: "Tabla de exportadores" }).getByText(name),
  ).toBeVisible();
});
