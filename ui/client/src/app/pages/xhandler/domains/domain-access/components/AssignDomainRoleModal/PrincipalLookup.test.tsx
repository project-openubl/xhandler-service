import { describe, expect, it, vi } from "vitest";
import { userEvent } from "vitest/browser";
import { render } from "vitest-browser-react";

import type { PrincipalsView } from "@app/client/xhandler";

import { PrincipalLookup } from "./PrincipalLookup";

const NOBODY: PrincipalsView = { users: [], groups: [] };

describe("PrincipalLookup", () => {
  it("adds what an exact lookup finds, on Enter", async () => {
    const lookup = vi.fn(async () => ({
      users: [{ id: "u1", username: "bob", email: "bob@example.com" }],
      groups: [],
    }));
    const onChange = vi.fn();
    const screen = await render(
      <PrincipalLookup
        id="p"
        lookup={lookup}
        users={[]}
        groups={["contadores"]}
        onChange={onChange}
      />,
    );
    await screen
      .getByRole("textbox", { name: "Usuario, correo o grupo" })
      .fill("bob@example.com");
    await userEvent.keyboard("{Enter}");
    await vi.waitFor(() =>
      expect(onChange).toHaveBeenCalledWith({
        users: ["bob"],
        groups: ["contadores"],
      }),
    );
    expect(lookup).toHaveBeenCalledWith("bob@example.com");
  });

  it("says so when nobody matches", async () => {
    const onChange = vi.fn();
    const screen = await render(
      <PrincipalLookup
        id="p"
        lookup={vi.fn(async () => NOBODY)}
        users={[]}
        groups={[]}
        onChange={onChange}
      />,
    );
    await screen
      .getByRole("textbox", { name: "Usuario, correo o grupo" })
      .fill("nadie");
    await screen.getByRole("button", { name: "Buscar" }).click();
    await expect
      .element(
        screen.getByText("No se encontró ningún usuario ni grupo «nadie»."),
      )
      .toBeVisible();
    expect(onChange).not.toHaveBeenCalled();
  });

  it("shows the chosen ones as chips that can be removed", async () => {
    const onChange = vi.fn();
    const screen = await render(
      <PrincipalLookup
        id="p"
        lookup={vi.fn(async () => NOBODY)}
        users={["bob"]}
        groups={["contadores"]}
        onChange={onChange}
      />,
    );
    await screen.getByRole("button", { name: "Quitar a bob" }).click();
    expect(onChange).toHaveBeenCalledWith({
      users: [],
      groups: ["contadores"],
    });
  });
});
