import type { ReactNode } from "react";

import type { Link } from "@tanstack/react-router";
import { describe, expect, it, vi } from "vitest";
import { render } from "vitest-browser-react";

import { useDomainPermissions } from "@app/hooks/useDomainPermissions";
import { useNotifications } from "@app/hooks/useNotifications";
import {
  useDomainDeleteMutation,
  useDomainDetailQuery,
  useDomainUpdateMutation,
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
  useDomainUpdateMutation: vi.fn(),
}));

const remove = vi.fn();

const setUp = ({ isAdmin }: { isAdmin: boolean }) => {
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
      id: "t1",
      name: "bodega",
      description: "Bodega SAC",
      status: "active",
    },
    isLoading: false,
    error: null,
  } as unknown as ReturnType<typeof useDomainDetailQuery>);
  vi.mocked(useNotificationSettingsQuery).mockReturnValue({
    data: { notification_email: "avisos@bodega.pe" },
    isLoading: false,
    error: null,
  } as unknown as ReturnType<typeof useNotificationSettingsQuery>);
  const rename = vi.fn();
  vi.mocked(useDomainUpdateMutation).mockReturnValue({
    mutate: rename,
    isPending: false,
  } as unknown as ReturnType<typeof useDomainUpdateMutation>);
  vi.mocked(useNotificationSettingsMutation).mockReturnValue({
    mutate: vi.fn(),
    isPending: false,
  } as unknown as ReturnType<typeof useNotificationSettingsMutation>);
  return rename;
};

describe("DomainSettings", () => {
  it("starts the forms with the current name, description and notification email", async () => {
    setUp({ isAdmin: true });
    const screen = await render(<DomainSettings />);

    await expect
      .element(screen.getByRole("textbox", { name: "Nombre", exact: true }))
      .toHaveValue("bodega");
    await expect
      .element(
        screen.getByRole("textbox", { name: "Descripción", exact: true }),
      )
      .toHaveValue("Bodega SAC");
    await expect
      .element(screen.getByRole("textbox", { name: "Correo", exact: true }))
      .toHaveValue("avisos@bodega.pe");
  });

  it("renames the domain", async () => {
    const rename = setUp({ isAdmin: true });
    const screen = await render(<DomainSettings />);

    await screen
      .getByRole("textbox", { name: "Nombre", exact: true })
      .fill("bodega-norte");
    await screen.getByRole("button", { name: "Guardar dominio" }).click();

    await expect.poll(() => rename.mock.calls.length).toBe(1);
    expect(rename.mock.calls[0][0]).toEqual({
      name: "bodega-norte",
      description: "Bodega SAC",
    });
  });

  it("rejects a name that can't be a path segment", async () => {
    const rename = setUp({ isAdmin: true });
    const screen = await render(<DomainSettings />);

    await screen
      .getByRole("textbox", { name: "Nombre", exact: true })
      .fill("bodega norte");
    await screen.getByRole("button", { name: "Guardar dominio" }).click();

    await expect
      .element(
        screen.getByText("Usa solo letras, números, guiones y guiones bajos"),
      )
      .toBeVisible();
    expect(rename).not.toHaveBeenCalled();
  });

  it("asks for a name", async () => {
    const rename = setUp({ isAdmin: true });
    const screen = await render(<DomainSettings />);

    await screen.getByRole("textbox", { name: "Nombre", exact: true }).fill("");
    await screen.getByRole("button", { name: "Guardar dominio" }).click();

    await expect
      .element(screen.getByText("Ingresa el nombre del dominio"))
      .toBeVisible();
    expect(rename).not.toHaveBeenCalled();
  });

  it("doesn't let a viewer rename", async () => {
    setUp({ isAdmin: false });
    const screen = await render(<DomainSettings />);

    await expect
      .element(screen.getByRole("button", { name: "Guardar dominio" }))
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
