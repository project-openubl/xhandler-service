import { expect, test } from "@support/fixtures";

test("shows the SUNAT services and confirms before pausing one", async ({
  page,
}) => {
  await page.goto("/plataforma/envios");
  await expect(
    page.getByRole("heading", { level: 1, name: "Envío a SUNAT" }),
  ).toBeVisible();

  // The setup sent a document to the SUNAT fake: its invoice service exists.
  const endpoints = page.getByRole("grid", {
    name: "Tabla de servicios de SUNAT",
  });
  const fake = endpoints.getByRole("row", {
    name: /Pruebas \(fake\) · Comprobantes/,
  });
  await expect(fake).toBeVisible();

  // Pausing names the service; going back changes nothing (other specs send to it).
  await fake.getByRole("button", { name: "Kebab toggle" }).click();
  const pauseItem = page.getByRole("menuitem", { name: /envíos$/ });
  await pauseItem.click();
  const confirm = page.getByRole("dialog");
  await expect(
    confirm.getByText(/Pruebas \(fake\) · Comprobantes/),
  ).toBeVisible();
  await confirm.getByRole("button", { name: "Volver" }).click();

  // A cap below 1 is refused in the form.
  await fake.getByRole("button", { name: "Kebab toggle" }).click();
  await page.getByRole("menuitem", { name: "Cambiar límite" }).click();
  const cap = page.getByRole("dialog", { name: "Cambiar límite de envíos" });
  await cap.getByLabel("Envíos simultáneos").fill("0");
  await cap.getByRole("button", { name: "Guardar" }).click();
  await expect(cap.getByText("El límite es al menos 1")).toBeVisible();
  await cap.getByRole("button", { name: "Cancelar" }).click();
});

test("looks up a task by domain and id and reports an unknown one", async ({
  page,
}) => {
  await page.goto("/plataforma/envios");
  // Tasks live in a domain (pulpcore's hrefs carry it): the lookup asks for both
  const taskForm = page
    .locator("form")
    .filter({ has: page.getByLabel("Identificador de la tarea") });
  await taskForm.getByLabel("Dominio").fill("default");
  const jobId = page.getByLabel("Identificador de la tarea");
  await jobId.fill("no-es-un-id");
  await expect(page.getByText("El identificador no es válido")).toBeVisible();
  await expect(
    page.getByRole("button", { name: "Buscar tarea" }),
  ).toBeDisabled();

  await jobId.fill("00000000-0000-0000-0000-000000000000");
  await page.getByRole("button", { name: "Buscar tarea" }).click();
  await expect(page.getByText("No se pudo leer la tarea")).toBeVisible();
});

test("runs harmless maintenance and lists the migrations", async ({ page }) => {
  // Clicks a page button until its confirmation dialog opens: the page may still re-render.
  const openDialog = async ({
    button,
    title,
  }: {
    button: string;
    title: string;
  }) => {
    const dialog = page.getByRole("dialog", { name: title });
    await expect(async () => {
      await page.getByRole("button", { name: button }).click();
      await expect(dialog).toBeVisible({ timeout: 2_000 });
    }).toPass();
    return dialog;
  };

  await page.goto("/plataforma/envios");

  // Purging only a domain's tasks older than ~11 years deletes nothing; it is a task.
  await page
    .locator("form")
    .filter({ has: page.getByLabel("Identificador de la tarea") })
    .getByLabel("Dominio")
    .fill("default");
  await page.getByLabel(/Purgar tareas terminadas/).fill("100000");
  await (
    await openDialog({
      button: "Purgar tareas",
      title: "¿Purgar las tareas terminadas?",
    })
  )
    .getByRole("button", { name: "Purgar tareas" })
    .click();
  await expect(
    page.getByText(/Se purgan las tareas terminadas de default/),
  ).toBeVisible();

  await (
    await openDialog({
      button: "Crear particiones",
      title: "¿Crear las particiones que falten?",
    })
  )
    .getByRole("button", { name: "Crear particiones" })
    .click();
  await expect(
    page.getByText("Se crearon las particiones que faltaban"),
  ).toBeVisible();

  // Key rotation only confirms here.
  await (
    await openDialog({
      button: "Rotar llaves",
      title: "¿Rotar las llaves?",
    })
  )
    .getByRole("button", { name: "Volver" })
    .click();

  await page.getByRole("button", { name: /Migraciones aplicadas/ }).click();
  await expect(
    page
      .getByRole("grid", { name: "Tabla de migraciones" })
      .getByRole("row")
      .nth(1),
  ).toBeVisible();
});
