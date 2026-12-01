import { describe, expect, it, vi } from "vitest";
import { render } from "vitest-browser-react";

import type { Domain } from "@app/client/xhandler";
import { useDomainPermissions } from "@app/hooks/useDomainPermissions";
import { useNotifications } from "@app/hooks/useNotifications";
import {
  useDomainAddRoleMutation,
  useDomainObjectRolesQuery,
  useDomainRemoveRoleMutation,
} from "@app/queries/xhandler/domains";

import { DomainAccessCard } from "./DomainAccessCard";

vi.mock(import("@app/hooks/useNotifications"), () => ({
  useNotifications: vi.fn(),
}));
vi.mock(import("@app/hooks/useDomainPermissions"), () => ({
  useDomainPermissions: vi.fn(),
}));
vi.mock(import("@app/queries/xhandler/domains"), () => ({
  useDomainObjectRolesQuery: vi.fn(),
  useDomainAddRoleMutation: vi.fn(),
  useDomainRemoveRoleMutation: vi.fn(),
}));

const domain = {
  name: "bodega",
  xh_href: "/xhandler/default/api/v1/domains/d1/",
} as Domain;

const setUp = ({ canManage }: { canManage: boolean }) => {
  const remove = vi.fn();
  vi.mocked(useNotifications).mockReturnValue({
    addNotification: vi.fn(),
  } as unknown as ReturnType<typeof useNotifications>);
  vi.mocked(useDomainPermissions).mockReturnValue({
    permissions: [],
    can: () => canManage,
    disabledProps: () =>
      canManage
        ? {}
        : {
            isAriaDisabled: true,
            tooltipProps: { content: "No tienes permiso." },
          },
  } as unknown as ReturnType<typeof useDomainPermissions>);
  vi.mocked(useDomainObjectRolesQuery).mockReturnValue({
    data: {
      roles: [{ role: "xhandler.domain_owner", users: ["alice"], groups: [] }],
    },
    isLoading: false,
    error: null,
  } as unknown as ReturnType<typeof useDomainObjectRolesQuery>);
  vi.mocked(useDomainAddRoleMutation).mockReturnValue({
    mutate: vi.fn(),
    isPending: false,
  } as unknown as ReturnType<typeof useDomainAddRoleMutation>);
  vi.mocked(useDomainRemoveRoleMutation).mockReturnValue({
    mutate: remove,
    isPending: false,
  } as unknown as ReturnType<typeof useDomainRemoveRoleMutation>);
  return remove;
};

describe("DomainAccessCard", () => {
  it("lists who holds which role on the domain and removes one", async () => {
    const remove = setUp({ canManage: true });
    const screen = await render(<DomainAccessCard domain={domain} />);

    await expect
      .element(screen.getByText("Propietario del dominio"))
      .toBeVisible();
    await screen
      .getByRole("button", { name: "Quitar alice de Propietario del dominio" })
      .click();
    expect(remove).toHaveBeenCalledWith({
      domain,
      body: { role: "xhandler.domain_owner", users: ["alice"] },
    });
  });

  it("doesn't let someone without manage_roles_domain assign roles", async () => {
    setUp({ canManage: false });
    const screen = await render(<DomainAccessCard domain={domain} />);

    await expect
      .element(screen.getByRole("button", { name: "Asignar rol" }))
      .toHaveAttribute("aria-disabled", "true");
  });
});
