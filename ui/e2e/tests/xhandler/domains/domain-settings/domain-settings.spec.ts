import {
  E2E_DOMAIN_LOCATION,
  randomDomainName,
} from "@support/helpers/domains";
import { expect, test } from "@support/fixtures";

test("shows the domain's data", async ({ page, domainsPage }) => {
  const domain = await domainsPage.firstDomain();
  test.skip(!domain, "the e2e user belongs to no domain");

  await page.goto(`/dominios/${domain}/configuracion`);
  await expect(
    page.getByRole("heading", {
      level: 1,
      name: "Configuración del dominio",
    }),
  ).toBeVisible();
  // The e2e user owns it: the owner's permissions are counted
  await expect(page.getByLabel("Datos del dominio")).toContainText(
    /\d+ permisos/,
  );
});

test("renames a domain and follows it to its new address", async ({
  page,
  domainsPage,
}) => {
  // Its own domain: renaming the shared one would break the specs running beside it
  const original = randomDomainName();
  await domainsPage.goto();
  await domainsPage.expectLoaded();
  await page.getByRole("button", { name: "Nuevo dominio" }).click();
  const dialog = page.getByRole("dialog", { name: "Nuevo dominio" });
  await dialog
    .getByRole("textbox", { name: "Nombre", exact: true })
    .fill(original);
  // pulp's storage_class is required: a directory on the stack's machine
  await dialog
    .getByRole("textbox", { name: "Ubicación", exact: true })
    .fill(`${E2E_DOMAIN_LOCATION}/${original}`);
  await dialog.getByRole("button", { name: "Crear" }).click();
  await page.getByPlaceholder("Filtrar por nombre").fill(original);
  await expect(
    page.getByRole("link", { name: original, exact: true }),
  ).toBeVisible();

  // Edited in the same modal as on Dominios
  await page.goto(`/dominios/${original}/configuracion`);
  await page.getByRole("button", { name: "Editar dominio" }).click();
  const edit = page.getByRole("dialog", {
    name: `Editar el dominio ${original}`,
  });
  const name = edit.getByRole("textbox", { name: "Nombre", exact: true });
  await expect(name).toHaveValue(original);
  const renamed = `${original}-renombrado`;
  await name.fill(renamed);
  await edit
    .getByRole("textbox", { name: "Descripción", exact: true })
    .fill("Renombrado por E2E");
  await edit.getByRole("button", { name: "Guardar" }).click();

  // Saving waits for the update job (asynchronous, as pulpcore's)
  await expect(page).toHaveURL(
    new RegExp(`/dominios/${renamed}/configuracion`),
    { timeout: 30_000 },
  );
  await expect(page.getByLabel("Datos del dominio")).toContainText(
    "Renombrado por E2E",
  );

  // The notification email of the renamed domain
  const email = `avisos-${Date.now()}@example.com`;
  const correo = page.getByRole("textbox", { name: "Correo", exact: true });
  await correo.fill(email);
  await page.getByRole("button", { name: "Guardar", exact: true }).click();
  await expect(page.getByText(`Los avisos llegarán a ${email}`)).toBeVisible();

  // Both come back from the API after a reload
  await page.reload();
  await expect(page.getByLabel("Datos del dominio")).toContainText(renamed);
  await expect(correo).toHaveValue(email);

  // The old name no longer resolves
  await page.goto(`/dominios/${original}/configuracion`);
  await expect(page.getByText("No se pudo cargar el dominio")).toBeVisible();
});

test("deletes an empty domain in the background, as Pulp", async ({
  page,
  domainsPage,
}) => {
  const name = randomDomainName();
  await domainsPage.goto();
  await domainsPage.expectLoaded();
  await page.getByRole("button", { name: "Nuevo dominio" }).click();
  const dialog = page.getByRole("dialog", { name: "Nuevo dominio" });
  await dialog.getByRole("textbox", { name: "Nombre", exact: true }).fill(name);
  await dialog
    .getByRole("textbox", { name: "Ubicación", exact: true })
    .fill(`${E2E_DOMAIN_LOCATION}/${name}`);
  await dialog.getByRole("button", { name: "Crear" }).click();
  await page.getByPlaceholder("Filtrar por nombre").fill(name);
  await expect(page.getByRole("link", { name, exact: true })).toBeVisible();

  await page.goto(`/dominios/${name}/configuracion`);
  await page.getByRole("button", { name: "Eliminar dominio" }).click();
  const confirm = page.getByRole("button", { name: "Eliminar", exact: true });
  await expect(confirm).toBeDisabled();
  await page.getByRole("dialog").getByRole("textbox").fill(name);
  await confirm.click();

  // Answered at once; a task deletes it and the list polls until its row is gone
  await expect(page).toHaveURL(/\/dominios$/);
  await expect(
    page.getByText(`Se está eliminando el dominio ${name}`),
  ).toBeVisible();
  await expect(page.getByRole("link", { name, exact: true })).toHaveCount(0);
  await expect(
    page.getByRole("grid", { name: "Tabla de dominios" }).getByText(name, {
      exact: true,
    }),
  ).toHaveCount(0, { timeout: 30_000 });
});
