import { readFixtures, randomDomainName } from "@support/helpers/domains";
import { expect, test } from "@support/fixtures";

test("lists the user's domains with the permissions they hold", async ({
  domainsPage,
}) => {
  await domainsPage.goto();
  await domainsPage.expectLoaded();

  // The setup signed the e2e user up for one: as its owner they hold some permissions there.
  await expect(
    domainsPage.table.getByRole("columnheader", { name: "Mis permisos" }),
  ).toBeVisible();
  await expect(
    domainsPage.table.getByRole("gridcell", { name: /^[1-9]\d*$/ }).first(),
  ).toBeVisible();
});

test("creates a domain and opens it by its name", async ({
  page,
  domainsPage,
}) => {
  await domainsPage.goto();
  await domainsPage.expectLoaded();

  await page.getByRole("button", { name: "Nuevo dominio" }).click();
  const dialog = page.getByRole("dialog", { name: "Nuevo dominio" });
  await dialog.getByRole("button", { name: "Crear" }).click();
  await expect(dialog.getByText("Ingresa el nombre del dominio")).toBeVisible();

  const name = dialog.getByRole("textbox", { name: "Nombre", exact: true });
  await name.fill("con espacios");
  await dialog.getByRole("button", { name: "Crear" }).click();
  await expect(
    dialog.getByText("Usa solo letras, números, guiones y guiones bajos"),
  ).toBeVisible();

  // Names are unique and the stack outlives the run: a random one
  const domain = randomDomainName();
  await name.fill(domain);
  await dialog
    .getByRole("textbox", { name: "Descripción", exact: true })
    .fill("Dominio de prueba E2E");
  await dialog.getByRole("button", { name: "Crear" }).click();

  // Stays on the list, as Pulp's, with the new row in it
  await expect(page.getByText(`Se creó el dominio ${domain}`)).toBeVisible();
  await expect(page).toHaveURL(/\/dominios$/);
  // The list pages by name: filter to find the new row
  await page.getByPlaceholder("Filtrar por nombre").fill(domain);
  await expect(
    page.getByRole("link", { name: domain, exact: true }),
  ).toBeVisible();
});

test("refuses a name already taken, in the form", async ({
  page,
  domainsPage,
}) => {
  const taken = readFixtures()?.domain;
  test.skip(!taken, "the setup prepared no domain");

  await domainsPage.goto();
  await domainsPage.expectLoaded();
  await page.getByRole("button", { name: "Nuevo dominio" }).click();
  const dialog = page.getByRole("dialog", { name: "Nuevo dominio" });
  await dialog
    .getByRole("textbox", { name: "Nombre", exact: true })
    .fill(taken!);
  await dialog.getByRole("button", { name: "Crear" }).click();

  // The server's name_taken message shows under the field; the dialog stays
  await expect(
    dialog.getByRole("textbox", { name: "Nombre", exact: true }),
  ).toHaveAttribute("aria-invalid", "true");
  await expect(dialog).toBeVisible();
});
