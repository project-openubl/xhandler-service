import { describe, expect, it, vi } from "vitest";
import { render } from "vitest-browser-react";

import type { PermissionView } from "@app/client/xhandler";

import { PermissionPicker } from "./PermissionPicker";

const PERMISSIONS: PermissionView[] = [
  {
    codename: "xhandler.emit_document",
    description: "Emitir comprobantes.",
    content_type: "company",
  },
  {
    codename: "xhandler.view_company",
    description: "Ver empresas.",
    content_type: "company",
  },
  {
    codename: "xhandler.view_group",
    description: "Ver usuarios.",
    content_type: "group",
  },
];

describe("PermissionPicker", () => {
  it("groups the catalog by model and counts the chosen ones", async () => {
    const screen = await render(
      <PermissionPicker
        id="p"
        permissions={PERMISSIONS}
        value={["xhandler.view_group"]}
        onChange={vi.fn()}
      />,
    );
    await expect
      .element(screen.getByRole("heading", { name: "Empresas" }))
      .toBeVisible();
    await expect
      .element(screen.getByRole("heading", { name: "Grupos" }))
      .toBeVisible();
    await expect.element(screen.getByText("1 permiso elegido")).toBeVisible();
    await expect
      .element(screen.getByRole("checkbox", { name: "xhandler.view_group" }))
      .toBeChecked();
  });

  it("searches by codename or description", async () => {
    const screen = await render(
      <PermissionPicker
        id="p"
        permissions={PERMISSIONS}
        value={[]}
        onChange={vi.fn()}
      />,
    );
    await screen
      .getByRole("textbox", { name: "Buscar permiso" })
      .fill("empresas");
    await expect
      .element(screen.getByRole("checkbox", { name: "xhandler.view_company" }))
      .toBeVisible();
    await expect
      .element(screen.getByRole("checkbox", { name: "xhandler.emit_document" }))
      .not.toBeInTheDocument();
    await expect
      .element(screen.getByText("Globales (usuarios, grupos y roles)"))
      .not.toBeInTheDocument();
  });

  it("adds and removes a permission", async () => {
    const onChange = vi.fn();
    const screen = await render(
      <PermissionPicker
        id="p"
        permissions={PERMISSIONS}
        value={["xhandler.view_company"]}
        onChange={onChange}
      />,
    );
    await screen
      .getByRole("checkbox", { name: "xhandler.emit_document" })
      .click();
    expect(onChange).toHaveBeenLastCalledWith([
      "xhandler.view_company",
      "xhandler.emit_document",
    ]);
    await screen
      .getByRole("checkbox", { name: "xhandler.view_company" })
      .click();
    expect(onChange).toHaveBeenLastCalledWith([]);
  });
});
