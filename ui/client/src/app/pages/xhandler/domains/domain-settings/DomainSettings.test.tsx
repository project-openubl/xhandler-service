import type { ReactNode } from "react";

import type { Link } from "@tanstack/react-router";
import { describe, expect, it, vi } from "vitest";
import { render } from "vitest-browser-react";

import type { Domain } from "@app/client/xhandler";
import { useDomainPermissions } from "@app/hooks/useDomainPermissions";
import { useNotifications } from "@app/hooks/useNotifications";
import {
  useDomainDeleteMutation,
  useDomainDetailQuery,
} from "@app/queries/xhandler/domains";
import {
  useNotificationSettingsMutation,
  useNotificationSettingsQuery,
} from "@app/queries/xhandler/notifications";

import { DomainSettings } from "./DomainSettings";

const navigate = vi.fn();
vi.mock(import("@tanstack/react-router"), () => ({
  useNavigate: () => navigate,
  // A plain anchor: the page only needs the link's text
  Link: (({ children }: { children: ReactNode }) => (
    <a href="#exportaciones">{children}</a>
  )) as unknown as typeof Link,
}));
vi.mock(import("@app/components/DomainContextSelector"), () => ({
  DomainContextSelector: () => null,
}));
vi.mock(import("@app/hooks/useSelectedDomain"), () => ({
  useSelectedDomain: () => "bodega",
}));
vi.mock(import("@app/hooks/useNotifications"), () => ({
  useNotifications: vi.fn(),
}));
vi.mock(import("@app/hooks/useDomainPermissions"), () => ({
  useDomainPermissions: vi.fn(),
}));
vi.mock(import("@app/queries/xhandler/notifications"), () => ({
  useNotificationSettingsQuery: vi.fn(),
  useNotificationSettingsMutation: vi.fn(),
}));
vi.mock(import("@app/queries/xhandler/domains"), () => ({
  useDomainDeleteMutation: vi.fn(),
  useDomainDetailQuery: vi.fn(),
}));
// The access card has its own queries and tests
vi.mock(import("./components/DomainAccessCard"), () => ({
  DomainAccessCard: () => null,
}));
// The modal has tests of its own: here it only reports a rename
vi.mock(import("@app/components/DomainModal"), () => ({
  DomainModal: (({
    isOpen,
    domain,
    onSaved,
  }: {
    isOpen: boolean;
    domain?: Domain;
    onSaved?: (domain: Domain) => void;
  }) =>
    isOpen ? (
      <button onClick={() => onSaved?.({ ...domain, name: "bodega-norte" })}>
        Renombrar a bodega-norte
      </button>
    ) : null) as never,
}));
vi.mock(import("@app/stores/useLastDomainStore"), () => ({
  useLastDomainStore: {
    getState: () => ({
      setLastDomain: vi.fn(),
      lastDomain: null,
      reset: vi.fn(),
    }),
  } as never,
}));

const remove = vi.fn();

const setUp = ({
  isAdmin,
  name = "bodega",
}: {
  isAdmin: boolean;
  name?: string;
}) => {
  vi.mocked(useDomainDeleteMutation).mockReturnValue({
    mutate: remove,
    isPending: false,
  } as unknown as ReturnType<typeof useDomainDeleteMutation>);
  vi.mocked(useDomainPermissions).mockReturnValue({
    permissions: isAdmin ? ["xhandler.change_domain"] : [],
    can: () => isAdmin,
    disabledProps: () =>
      isAdmin
        ? {}
        : {
            isAriaDisabled: true,
            tooltipProps: {
              content:
                "No tienes permiso para cambiar el dominio en este dominio.",
            },
          },
  } as unknown as ReturnType<typeof useDomainPermissions>);
  vi.mocked(useNotifications).mockReturnValue({
    addNotification: vi.fn(),
  } as unknown as ReturnType<typeof useNotifications>);
  vi.mocked(useDomainDetailQuery).mockReturnValue({
    data: {
      xh_href: "/xhandler/default/api/v1/domains/t1/",
      name,
      description: "Bodega SAC",
      xh_labels: { env: "prod" },
      storage_class: "xhandler.storage.FileSystem",
      storage_settings: {
        location: "/var/lib/xhandler/bodega",
        hidden_fields: [],
      },
    },
    isLoading: false,
    error: null,
  } as unknown as ReturnType<typeof useDomainDetailQuery>);
  vi.mocked(useNotificationSettingsQuery).mockReturnValue({
    data: { notification_email: "avisos@bodega.pe" },
    isLoading: false,
    error: null,
  } as unknown as ReturnType<typeof useNotificationSettingsQuery>);
  vi.mocked(useNotificationSettingsMutation).mockReturnValue({
    mutate: vi.fn(),
    isPending: false,
  } as unknown as ReturnType<typeof useNotificationSettingsMutation>);
};

describe("DomainSettings", () => {
  it("shows the domain's data, labels, storage and notification email", async () => {
    setUp({ isAdmin: true });
    const screen = await render(<DomainSettings />);

    await expect
      .element(screen.getByLabelText("Datos del dominio"))
      .toHaveTextContent("Bodega SAC");
    await expect.element(screen.getByText("env=prod")).toBeVisible();
    await expect
      .element(screen.getByText("/var/lib/xhandler/bodega"))
      .toBeVisible();
    await expect
      .element(screen.getByRole("textbox", { name: "Correo", exact: true }))
      .toHaveValue("avisos@bodega.pe");
  });

  it("edits the domain in the domain modal and follows a rename", async () => {
    setUp({ isAdmin: true });
    navigate.mockClear();
    const screen = await render(<DomainSettings />);

    await screen.getByRole("button", { name: "Editar dominio" }).click();
    await screen
      .getByRole("button", { name: "Renombrar a bodega-norte" })
      .click();

    expect(navigate).toHaveBeenCalledWith({
      to: "/dominios/$domain/configuracion",
      params: { domain: "bodega-norte" },
      replace: true,
    });
  });

  it("doesn't let a viewer edit the domain", async () => {
    setUp({ isAdmin: false });
    const screen = await render(<DomainSettings />);

    await expect
      .element(screen.getByRole("button", { name: "Editar dominio" }))
      .toHaveAttribute("aria-disabled", "true");
  });

  it("doesn't let the default domain be edited", async () => {
    setUp({ isAdmin: true, name: "default" });
    const screen = await render(<DomainSettings />);

    await expect
      .element(screen.getByRole("button", { name: "Editar dominio" }))
      .toHaveAttribute("aria-disabled", "true");
  });

  it("deletes the domain once its name is typed", async () => {
    setUp({ isAdmin: true });
    const screen = await render(<DomainSettings />);

    await screen.getByRole("button", { name: "Eliminar dominio" }).click();
    const confirm = screen.getByRole("button", {
      name: "Eliminar",
      exact: true,
    });
    await expect.element(confirm).toBeDisabled();
    await screen.getByRole("dialog").getByRole("textbox").fill("bodega");
    await confirm.click();

    await expect.poll(() => remove.mock.calls.length).toBe(1);
    expect(remove.mock.calls[0][0]).toMatchObject({ name: "bodega" });
  });

  it("doesn't let a non-owner delete the domain", async () => {
    setUp({ isAdmin: false });
    const screen = await render(<DomainSettings />);

    await expect
      .element(screen.getByRole("button", { name: "Eliminar dominio" }))
      .toHaveAttribute("aria-disabled", "true");
  });
});
