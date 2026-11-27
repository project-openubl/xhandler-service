import { expect, test } from "@support/fixtures";
import { NotificationsPage } from "@support/pom/domainAdminPages";

test("lists notifications and keeps the unread filter in the URL", async ({
  page,
  domainsPage,
}) => {
  const domain = await domainsPage.firstDomain();
  test.skip(!domain, "the e2e user belongs to no domain");

  const notifications = new NotificationsPage(page);
  await notifications.goto(domain!);
  await notifications.expectLoaded();

  await page.getByText("Solo no leídas").click();
  await expect(page).toHaveURL(/noLeidas=true/);

  await page.getByRole("button", { name: "Marcar todas como leídas" }).click();
  await expect(
    page.getByText("Se marcaron todas las notificaciones como leídas"),
  ).toBeVisible();
});
