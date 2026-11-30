import { expect, test } from "@support/fixtures";
import { NotificationPreferencesPage } from "@support/pom/domainAdminPages";

test("shows every notification kind with its channels", async ({
  page,
  domainsPage,
}) => {
  const domain = await domainsPage.firstDomain();
  test.skip(!domain, "the e2e user belongs to no domain");

  const preferences = new NotificationPreferencesPage(page);
  await preferences.goto(domain!);
  await preferences.expectLoaded();
  await expect(
    preferences.table.getByText("Certificado por vencer"),
  ).toBeVisible();
  await expect(
    page.getByRole("switch", { name: "Correo: Certificado por vencer" }),
  ).toBeVisible();
});
