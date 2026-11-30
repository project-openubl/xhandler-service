import type { ReactNode } from "react";

import type { Link } from "@tanstack/react-router";
import { describe, expect, it, vi } from "vitest";
import { render } from "vitest-browser-react";

import { useDomainsEnabled } from "@app/hooks/useDomainsEnabled";
import { useNotifications } from "@app/hooks/useNotifications";
import {
  useDomainDeleteMutation,
  useMyDomainsQuery,
} from "@app/queries/xhandler/domains";

import { DomainList } from "./DomainList";

vi.mock(import("@tanstack/react-router"), () => ({
  // A plain anchor: the page only needs the link's text
  Link: (({ children }: { children: ReactNode }) => (
    <a href="#dominio">{children}</a>
  )) as unknown as typeof Link,
}));
vi.mock(import("@app/hooks/useDomainPermissions"), () => ({
  domainDeniedProps: () => ({ isAriaDisabled: true }),
}));
vi.mock(import("@app/hooks/useDomainsEnabled"), () => ({
  useDomainsEnabled: vi.fn(),
}));
vi.mock(import("@app/hooks/useNotifications"), () => ({
  useNotifications: vi.fn(),
}));
vi.mock(import("@app/queries/xhandler/domains"), () => ({
  isDomainDeleting: (domain: { status?: string }) =>
    domain.status === "deleting",
  useDomainDeleteMutation: vi.fn(),
  useMyDomainsQuery: vi.fn(),
}));
vi.mock(import("./components/CreateDomainModal"), () => ({
  CreateDomainModal: () => null,
}));

const setUp = (
  domains: { name: string; status: string }[],
  { enabled = true }: { enabled?: boolean } = {},
) => {
  vi.mocked(useDomainsEnabled).mockReturnValue(enabled);
  vi.mocked(useMyDomainsQuery).mockClear();
  vi.mocked(useNotifications).mockReturnValue({
    addNotification: vi.fn(),
  } as unknown as ReturnType<typeof useNotifications>);
  vi.mocked(useDomainDeleteMutation).mockReturnValue({
    mutate: vi.fn(),
    isPending: false,
  } as unknown as ReturnType<typeof useDomainDeleteMutation>);
  vi.mocked(useMyDomainsQuery).mockReturnValue({
    data: domains.map((domain) => ({
      ...domain,
      id: domain.name,
      permissions: ["xhandler.delete_domain"],
    })),
    isLoading: false,
    error: null,
  } as unknown as ReturnType<typeof useMyDomainsQuery>);
};

describe("DomainList", () => {
  it("shows a domain being deleted, without a link, as pulp-ui-2 shows a task", async () => {
    setUp([
      { name: "bodega", status: "active" },
      { name: "antiguo", status: "deleting" },
    ]);
    const screen = await render(<DomainList />);

    await expect
      .element(screen.getByRole("columnheader", { name: "Estado" }))
      .toBeVisible();
    await expect.element(screen.getByText("Eliminando…")).toBeVisible();
    await expect
      .element(screen.getByRole("link", { name: "bodega" }))
      .toBeVisible();
    expect(
      screen.getByRole("link", { name: "antiguo" }).elements(),
    ).toHaveLength(0);
  });

  it("has no Estado column while nothing is being deleted", async () => {
    setUp([{ name: "bodega", status: "active" }]);
    const screen = await render(<DomainList />);

    await expect
      .element(screen.getByRole("link", { name: "bodega" }))
      .toBeVisible();
    expect(
      screen.getByRole("columnheader", { name: "Estado" }).elements(),
    ).toHaveLength(0);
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
    expect(useMyDomainsQuery).not.toHaveBeenCalled();
  });

  it("doesn't let the default domain be deleted", async () => {
    setUp([{ name: "default", status: "active" }]);
    const screen = await render(<DomainList />);

    await screen.getByRole("button", { name: /acciones|kebab/i }).click();
    await expect
      .element(screen.getByRole("menuitem", { name: "Eliminar" }))
      .toHaveAttribute("aria-disabled", "true");
  });
});
