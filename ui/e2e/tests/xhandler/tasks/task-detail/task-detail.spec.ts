import { expect, test } from "@support/fixtures";
import { TasksPage } from "@support/pom/pages";

test("opens a task from Tareas with its state, times and resources", async ({
  page,
  domainsPage,
}) => {
  const domain = await domainsPage.firstDomain();
  test.skip(!domain, "the e2e user belongs to no domain");

  // The setup issued a document: at least its send attempt ran as a task.
  const tasks = new TasksPage(page);
  await tasks.goto(domain!);
  await tasks.expectLoaded();
  const first = tasks.table.getByRole("link").first();
  const name = await first.innerText();
  await first.click();

  await expect(page.getByRole("heading", { name, level: 1 })).toBeVisible();
  const details = page
    .getByRole("group", { name: "Detalle de la tarea" })
    .or(page.getByLabel("Detalle de la tarea"));
  await expect(details.getByText("Estado")).toBeVisible();
  await expect(details.getByText("Recursos reservados")).toBeVisible();

  await page.getByRole("link", { name: "Tareas" }).first().click();
  await tasks.expectLoaded();
});

test("an unknown task is a 404 page", async ({ page, domainsPage }) => {
  const domain = await domainsPage.firstDomain();
  test.skip(!domain, "the e2e user belongs to no domain");

  await page.goto(
    `/dominios/${domain}/tareas/00000000-0000-0000-0000-000000000000`,
  );
  await expect(
    page.getByRole("heading", { name: "404: La página no existe" }),
  ).toBeVisible();
});
