import { expect, test } from "@support/fixtures";
import { ExportsPage } from "@support/pom/documentDataPages";

// Requesting an export starts a job and allows one per hour: the spec only reads.
test("lists the domain's exports", async ({ page, domainsPage }) => {
  const domain = await domainsPage.firstDomain();
  test.skip(!domain, "the e2e user belongs to no domain");

  const exports = new ExportsPage(page);
  await exports.goto(domain!);
  await exports.expectLoaded();
  await expect(
    page.getByRole("button", { name: "Nueva exportación" }),
  ).toBeVisible();
});
