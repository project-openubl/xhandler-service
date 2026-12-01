import { expect, test } from "@support/fixtures";
import {
  E2E_DOMAIN_LOCATION,
  readFixtures,
  randomDomainName,
} from "@support/helpers/domains";

test("lists the domains the user may view, with their storage", async ({
  domainsPage,
}) => {
  await domainsPage.goto();
  await domainsPage.expectLoaded();

  // The setup prepared one; the list is scoped by view_domain (pulp's queryset scoping)
  await expect(
    domainsPage.table.getByRole("columnheader", { name: "Almacenamiento" }),
  ).toBeVisible();
  await expect(domainsPage.rows().first()).toBeVisible();
});

test("creates a domain with a label, finds it by name and label, edits and deletes it", async ({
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

  // Names are unique and the stack outlives the run: a random one. pulp's storage_class is
  // required: a directory on the stack's machine (it has no second S3 or Azure)
  const domain = randomDomainName();
  await name.fill(domain);
  await dialog
    .getByRole("textbox", { name: "Ubicación", exact: true })
    .fill(`${E2E_DOMAIN_LOCATION}/${domain}`);
  await dialog
    .getByRole("textbox", { name: "Descripción", exact: true })
    .fill("Dominio de prueba E2E");
  await dialog
    .getByRole("textbox", { name: "Nueva etiqueta" })
    .fill(`e2e=${domain}`);
  await dialog.getByRole("button", { name: "Agregar etiqueta" }).click();
  await dialog.getByRole("button", { name: "Crear" }).click();

  // Stays on the list, as Pulp's, with the new row in it
  await expect(page.getByText(`Se creó el dominio ${domain}`)).toBeVisible();
  await expect(page).toHaveURL(/\/dominios$/);
  // Found by its label (xh_label_select): the toolbar shows one filter at a time
  await domainsPage.chooseFilter("Nombre", "Etiqueta");
  await page
    .getByPlaceholder("clave, clave=valor, !clave…")
    .fill(`e2e=${domain}`);
  const row = domainsPage.table.getByRole("row").filter({ hasText: domain });
  await expect(
    row.getByRole("link", { name: domain, exact: true }),
  ).toBeVisible();
  await expect(row).toContainText("Sistema de archivos");
  // …and by its name
  await page.getByRole("button", { name: "Limpiar filtros" }).first().click();
  await domainsPage.chooseFilter("Etiqueta", "Nombre");
  await page.getByPlaceholder("Filtrar por nombre").fill(domain);
  await expect(row).toContainText(`e2e=${domain}`);

  // Edited in the modal: the description, through the update job
  await row.getByRole("button", { name: /acciones|kebab/i }).click();
  await page.getByRole("menuitem", { name: "Editar", exact: true }).click();
  const edit = page.getByRole("dialog", {
    name: `Editar el dominio ${domain}`,
  });
  await edit
    .getByRole("textbox", { name: "Descripción", exact: true })
    .fill("Editado por E2E");
  await edit.getByRole("button", { name: "Guardar" }).click();
  await expect(row).toContainText("Editado por E2E", { timeout: 30_000 });

  // Deleted by a task, as pulpcore's: the row goes once the task ends
  await row.getByRole("button", { name: /acciones|kebab/i }).click();
  await page.getByRole("menuitem", { name: "Eliminar" }).click();
  await page.getByRole("dialog").getByRole("textbox").fill(domain);
  await page.getByRole("button", { name: "Eliminar", exact: true }).click();
  await expect(
    page.getByText(`Se está eliminando el dominio ${domain}`),
  ).toBeVisible();
  await expect(
    domainsPage.table.getByText(domain, { exact: true }),
  ).toHaveCount(0, {
    timeout: 30_000,
  });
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
  await dialog
    .getByRole("textbox", { name: "Ubicación", exact: true })
    .fill(`${E2E_DOMAIN_LOCATION}/taken`);
  await dialog.getByRole("button", { name: "Crear" }).click();

  // The server's name_taken message shows under the field; the dialog stays
  await expect(
    dialog.getByRole("textbox", { name: "Nombre", exact: true }),
  ).toHaveAttribute("aria-invalid", "true");
  await expect(dialog).toBeVisible();
});
