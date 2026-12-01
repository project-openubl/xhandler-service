import { describe, expect, it, vi } from "vitest";
import { render } from "vitest-browser-react";

import { useGlobalPermissions } from "@app/hooks/useGlobalPermissions";
import {
  useRoleAssignmentRemoveMutation,
  useRoleAssignmentsListQuery,
} from "@app/queries/xhandler/roleAssignments";

import { RoleAssignmentsTab } from "./RoleAssignmentsTab";

vi.mock(import("@tanstack/react-router"), async (importOriginal) => {
  const { createElement } = await import("react");
  return {
    ...(await importOriginal()),
    Link: (({ children }: { children: React.ReactNode }) =>
      createElement("a", { href: "/dominios" }, children)) as never,
  };
});
vi.mock(import("@app/hooks/useNotifications"), () => ({
  useNotifications: vi.fn(() => ({ addNotification: vi.fn() })),
}));
// URL state needs a router: keep each piece in React state instead
vi.mock(import("@app/hooks/usePersistentState"), async () => {
  const { useState } = await import("react");
  return {
    definePersistentState: ((definition: unknown) => definition) as never,
    usePersistentState: (({ defaultValue }: { defaultValue: unknown }) =>
      useState(defaultValue)) as never,
  };
});
vi.mock(import("@app/hooks/useGlobalPermissions"), () => ({
  useGlobalPermissions: vi.fn(),
}));
// The assign modal's reads, never opened here
vi.mock(import("@app/queries/xhandler/roles"), () => ({
  useRolesListQuery: vi.fn(),
}));
vi.mock(import("@app/queries/xhandler/domains"), () => ({
  findDomainByName: vi.fn(),
  useDomainDetailQuery: vi.fn(() => ({})) as never,
  useDomainNamesQuery: vi.fn(() => ({
    "/xhandler/default/api/v1/domains/0190a0a0-0000-7000-8000-000000000001/":
      "bodega",
  })),
  useDomainsListQuery: vi.fn(() => ({
    data: { count: 0, next: null, previous: null, results: [] },
  })) as never,
}));
vi.mock(import("@app/queries/xhandler/roleAssignments"), () => ({
  useRoleAssignmentsAddMutation: vi.fn(),
  useRoleAssignmentsListQuery: vi.fn(),
  useRoleAssignmentRemoveMutation: vi.fn(),
}));

const setUp = ({ canManage }: { canManage: boolean }) => {
  vi.mocked(useGlobalPermissions).mockReturnValue({
    can: () => canManage,
    disabledProps: () =>
      canManage
        ? {}
        : {
            isAriaDisabled: true,
            tooltipProps: {
              content: "No tienes permiso para asignar roles a usuarios.",
            },
          },
  } as unknown as ReturnType<typeof useGlobalPermissions>);
  vi.mocked(useRoleAssignmentsListQuery).mockReturnValue({
    data: {
      results: [
        {
          id: "a1",
          role: "xhandler.domain_viewer",
          description: "Ve el dominio",
          permissions: ["xhandler.view_domain", "xhandler.view_company"],
          domain:
            "/xhandler/default/api/v1/domains/0190a0a0-0000-7000-8000-000000000001/",
          created_at: "2026-11-01T10:00:00Z",
        },
        {
          id: "a2",
          role: "xhandler.iam_viewer",
          permissions: ["xhandler.view_user"],
          created_at: "2026-11-02T10:00:00Z",
        },
      ],
      count: 3,
      next: null,
      previous: null,
    },
    isLoading: false,
    error: null,
  } as unknown as ReturnType<typeof useRoleAssignmentsListQuery>);
  vi.mocked(useRoleAssignmentRemoveMutation).mockReturnValue({
    mutate: vi.fn(),
    isPending: false,
  } as unknown as ReturnType<typeof useRoleAssignmentRemoveMutation>);
};

describe("RoleAssignmentsTab", () => {
  it("lists the roles with their scope: a domain or global", async () => {
    setUp({ canManage: true });
    const screen = await render(
      <RoleAssignmentsTab kind="user" id="u1" name="bob" />,
    );
    const table = screen.getByRole("grid", {
      name: "Tabla de roles asignados",
    });
    await expect
      .element(table.getByRole("link", { name: "bodega" }))
      .toBeVisible();
    await expect.element(table.getByText("Global")).toBeVisible();
    await expect
      .element(screen.getByRole("button", { name: "Asignar rol" }))
      .toBeEnabled();
  });

  it("disables assign and remove without the manage permission", async () => {
    setUp({ canManage: false });
    const screen = await render(
      <RoleAssignmentsTab kind="user" id="u1" name="bob" />,
    );
    await expect
      .element(screen.getByRole("button", { name: "Asignar rol" }))
      .toHaveAttribute("aria-disabled", "true");
    await screen.getByRole("button", { name: "Kebab toggle" }).first().click();
    await expect
      .element(screen.getByRole("menuitem", { name: "Quitar" }))
      .toHaveAttribute("aria-disabled", "true");
  });
});
