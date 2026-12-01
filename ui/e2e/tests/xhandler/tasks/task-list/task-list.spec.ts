import { expect, test } from "@support/fixtures";

test("lists a domain's tasks and filters them by state", async ({
  page,
  domainsPage,
  tasksPage,
}) => {
  const domain = await domainsPage.firstDomain();
  test.skip(!domain, "the e2e user belongs to no domain");

  await tasksPage.goto(domain!);
  await tasksPage.expectLoaded();

  await tasksPage.chooseFilter("Nombre", "Estado");
  await page.getByRole("button", { name: "Filtrar por estado" }).click();
  await page.getByRole("option", { name: "Fallida" }).click();
  await expect(page).toHaveURL(/estado=failed/);

  // One state at a time: a second pick replaces the first.
  await page.getByRole("button", { name: "Filtrar por estado" }).click();
  await page.getByRole("option", { name: "En espera" }).click();
  await expect(page).toHaveURL(/estado=waiting/);
  await expect(page).not.toHaveURL(/estado=failed/);
});
