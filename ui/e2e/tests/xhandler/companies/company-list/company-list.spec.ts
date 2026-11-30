import { expect, test } from "@support/fixtures";

test("lists a domain's companies and opens one", async ({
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
  await expect(firstCompany).toBeVisible();
  const ruc = await firstCompany.textContent();
  await firstCompany.click();
  await expect(page.getByLabel("Datos de la empresa")).toContainText(ruc ?? "");
});
