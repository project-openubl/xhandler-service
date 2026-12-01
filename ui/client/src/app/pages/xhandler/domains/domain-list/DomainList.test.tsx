import type { ReactNode } from "react";

import type { Link } from "@tanstack/react-router";
import { describe, expect, it, vi } from "vitest";
import { render } from "vitest-browser-react";

import { useDomainsEnabled } from "@app/hooks/useDomainsEnabled";
import { useNotifications } from "@app/hooks/useNotifications";
import {
  useDomainDeleteMutation,
  useDomainsListQuery,
  useMyDomainsPermissionsQueries,
} from "@app/queries/xhandler/domains";

import { DomainList } from "./DomainList";

vi.mock(import("@tanstack/react-router"), () => ({
  // A plain anchor: the page only needs the link's text
  Link: (({ children }: { children: ReactNode }) => (
    <a href="#dominio">{children}</a>
  )) as unknown as typeof Link,
  // listState's route helpers, unused here
  stripSearchParams: (() => undefined) as never,
}));
vi.mock(import("@app/hooks/useDomainPermissions"), () => ({
  domainDeniedProps: () => ({ isAriaDisabled: true }),
}));
vi.mock(import("@app/hooks/useDomainsEnabled"), () => ({
  useDomainsEnabled: vi.fn(),
}));
vi.mock(import("@app/hooks/usePersistentState"), async () => {
  const { useState } = await import("react");
  return {
    definePersistentState: ((definition: unknown) => definition) as never,
    usePersistentState: (({ defaultValue }: { defaultValue: unknown }) =>
      useState(defaultValue)) as never,
  };
});
vi.mock(import("@app/hooks/useGlobalPermissions"), () => ({
  useGlobalPermissions: (() => ({
    disabledProps: () => ({}),
    me: { is_platform_admin: false, permissions: [] },
  })) as never,
}));
vi.mock(import("@app/hooks/useNotifications"), () => ({
  useNotifications: vi.fn(),
}));
vi.mock(import("@app/queries/xhandler/domains"), () => ({
  isDomainDeleting: (domain: { status?: string }) =>
    domain.status === "deleting",
  isDomainInFlight: (domain: { status?: string }) =>
    domain.status === "deleting" || domain.status === "migrating",
  useDomainDeleteMutation: vi.fn(),
  useDomainsListQuery: vi.fn(),
  useMyDomainsPermissionsQueries: vi.fn(),
}));
// The modals have tests of their own
vi.mock(import("@app/components/DomainModal"), () => ({
  DomainModal: () => null,
}));
vi.mock(import("./components/DomainMigrateModal"), () => ({
  DomainMigrateModal: () => null,
}));
vi.mock(import("./components/EditDomainLabelsModal"), () => ({
  EditDomainLabelsModal: () => null,
}));

interface ITestDomain {
  name: string;
  status: string;
  labels?: Record<string, string>;
  storage_class?: string;
  storage_settings?: { endpoint?: string; bucket?: string; region?: string };
  permissions?: string[];
}

const setUp = (
  domains: ITestDomain[],
  { enabled = true }: { enabled?: boolean } = {},
) => {
  vi.mocked(useDomainsEnabled).mockReturnValue(enabled);
  vi.mocked(useDomainsListQuery).mockClear();
  vi.mocked(useNotifications).mockReturnValue({
    addNotification: vi.fn(),
  } as unknown as ReturnType<typeof useNotifications>);
  vi.mocked(useDomainDeleteMutation).mockReturnValue({
    mutate: vi.fn(),
    isPending: false,
  } as unknown as ReturnType<typeof useDomainDeleteMutation>);
  // Each row's my_permissions (the list spans domains)
  vi.mocked(useMyDomainsPermissionsQueries).mockReturnValue(
    Object.fromEntries(
      domains.map((domain) => [
        domain.name,
        domain.permissions ?? [
          "xhandler.change_domain",
          "xhandler.delete_domain",
        ],
      ]),
    ),
  );
  vi.mocked(useDomainsListQuery).mockReturnValue({
    data: {
      results: domains.map(({ permissions: _permissions, ...domain }) => ({
        ...domain,
        id: domain.name,
      })),
      count: 3,
      next: null,
      previous: null,
    },
    isLoading: false,
    error: null,
  } as unknown as ReturnType<typeof useDomainsListQuery>);
};

const openActions = async (
  screen: Awaited<ReturnType<typeof render>>,
  name: string,
) => {
  await screen
    .getByRole("row")
    .filter({ hasText: name })
    .getByRole("button", { name: /acciones|kebab/i })
    .click();
};

describe("DomainList", () => {
  it("shows an operation in flight in a status column, as pulp-ui-2's task status", async () => {
    setUp([
      { name: "bodega", status: "active" },
      { name: "antiguo", status: "deleting" },
      { name: "mudanza", status: "migrating" },
    ]);
    const screen = await render(<DomainList />);

    await expect
      .element(screen.getByRole("columnheader", { name: "Estado" }))
      .toBeVisible();
    await expect.element(screen.getByText("Eliminando…")).toBeVisible();
    await expect
      .element(screen.getByText("Migrando almacenamiento…"))
      .toBeVisible();
    // A deleting domain's pages are gone: no link
    await expect
      .element(screen.getByRole("link", { name: "bodega" }))
      .toBeVisible();
    expect(
      screen.getByRole("link", { name: "antiguo" }).elements(),
    ).toHaveLength(0);
  });

  it("has no status column while nothing is in flight", async () => {
    setUp([{ name: "bodega", status: "active" }]);
    const screen = await render(<DomainList />);

    await expect
      .element(screen.getByRole("link", { name: "bodega" }))
      .toBeVisible();
    expect(
      screen.getByRole("columnheader", { name: "Estado" }).elements(),
    ).toHaveLength(0);
  });

  it("shows labels and storage, and expands the storage details without secrets", async () => {
    setUp([
      {
        name: "bodega",
        status: "active",
        labels: { env: "prod" },
        storage_class: "s3",
        storage_settings: {
          endpoint: "https://s3.example.pe",
          bucket: "bodega-files",
          region: "us-east-1",
        },
      },
    ]);
    const screen = await render(<DomainList />);

    await expect.element(screen.getByText("env=prod")).toBeVisible();
    await screen.getByRole("button", { name: "S3: bodega-files" }).click();
    await expect
      .element(screen.getByText("https://s3.example.pe"))
      .toBeVisible();
    await expect.element(screen.getByText("Sin credenciales")).toBeVisible();
  });

  it("says domains are disabled instead of listing them", async () => {
    setUp([{ name: "bodega", status: "active" }], { enabled: false });
    const screen = await render(<DomainList />);

    await expect
      .element(
        screen.getByRole("heading", {
          name: "Los dominios están desactivados",
        }),
      )
      .toBeVisible();
    expect(useDomainsListQuery).not.toHaveBeenCalled();
  });

  it("doesn't let the default domain be edited, migrated or deleted", async () => {
    setUp([{ name: "default", status: "active" }]);
    const screen = await render(<DomainList />);

    await openActions(screen, "default");
    for (const name of [
      "Editar",
      "Editar etiquetas",
      "Migrar almacenamiento",
      "Eliminar",
    ]) {
      await expect
        .element(screen.getByRole("menuitem", { name, exact: true }))
        .toHaveAttribute("aria-disabled", "true");
    }
  });

  it("gates each row's actions by that row's own permissions", async () => {
    setUp([
      {
        name: "ajeno",
        status: "active",
        permissions: ["xhandler.view_domain"],
      },
      { name: "propio", status: "active" },
    ]);
    const screen = await render(<DomainList />);

    await openActions(screen, "ajeno");
    await expect
      .element(screen.getByRole("menuitem", { name: "Editar", exact: true }))
      .toHaveAttribute("aria-disabled", "true");
    await expect
      .element(screen.getByRole("menuitem", { name: "Eliminar" }))
      .toHaveAttribute("aria-disabled", "true");
  });
});
