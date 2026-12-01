import { test as base } from "@playwright/test";

import {
  CompaniesPage,
  ContribuyentesPage,
  TasksPage,
  DomainsPage,
  VersionsPage,
} from "./pom/pages";

interface ITestFixtures {
  contribuyentesPage: ContribuyentesPage;
  versionsPage: VersionsPage;
  domainsPage: DomainsPage;
  companiesPage: CompaniesPage;
  tasksPage: TasksPage;
}

/** Playwright's `test` with the page objects; specs import `test`/`expect` from here. */
export const test = base.extend<ITestFixtures>({
  contribuyentesPage: async ({ page }, provide) =>
    provide(new ContribuyentesPage(page)),
  versionsPage: async ({ page }, provide) => provide(new VersionsPage(page)),
  domainsPage: async ({ page }, provide) => provide(new DomainsPage(page)),
  companiesPage: async ({ page }, provide) => provide(new CompaniesPage(page)),
  tasksPage: async ({ page }, provide) => provide(new TasksPage(page)),
});

export { expect } from "@playwright/test";
