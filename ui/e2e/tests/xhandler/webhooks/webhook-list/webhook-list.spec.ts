import { expect, test } from "@support/fixtures";
import { WebhooksPage } from "@support/pom/domainAdminPages";

test("lists the domain's webhooks and validates a new one", async ({
  page,
  domainsPage,
}) => {
  const domain = await domainsPage.firstDomain();
  test.skip(!domain, "the e2e user belongs to no domain");

  const webhooks = new WebhooksPage(page);
  await webhooks.goto(domain!);
  await webhooks.expectLoaded();

  await page.getByRole("button", { name: "Nuevo webhook" }).click();
  const dialog = page.getByRole("dialog", { name: "Nuevo webhook" });
  await dialog.getByRole("textbox", { name: "URL" }).fill("http://erp.pe/x");
  await dialog.getByRole("button", { name: "Crear webhook" }).click();
  await expect(dialog.getByText("La URL debe usar https")).toBeVisible();
  await dialog.getByRole("button", { name: "Cancelar" }).click();
  await expect(dialog).toBeHidden();
});
