import { describe, expect, it, vi } from "vitest";
import { render } from "vitest-browser-react";

import { useNotifications } from "@app/hooks/useNotifications";
import { useDomainLabelsMutation } from "@app/queries/xhandler/domains";

import { EditDomainLabelsModal } from "./EditDomainLabelsModal";
import { labelChanges } from "./labelChanges";

vi.mock(import("@app/hooks/useNotifications"), () => ({
  useNotifications: vi.fn(),
}));
vi.mock(import("@app/queries/xhandler/domains"), () => ({
  useDomainLabelsMutation: vi.fn(),
}));

const bodega = {
  name: "bodega",
  xh_href: "/xhandler/default/api/v1/domains/01a2-d1/",
  xh_labels: { env: "prod" },
};

describe("labelChanges", () => {
  it("sets new and changed labels and unsets removed ones", () => {
    expect(
      labelChanges({
        before: { env: "prod", zona: "sur", equipo: "a" },
        after: { env: "prod", zona: "norte", nuevo: "" },
      }),
    ).toEqual({ set: { zona: "norte", nuevo: "" }, unset: ["equipo"] });
  });
});

describe("EditDomainLabelsModal", () => {
  it("saves the changes as set and unset requests", async () => {
    vi.mocked(useNotifications).mockReturnValue({
      addNotification: vi.fn(),
    } as unknown as ReturnType<typeof useNotifications>);
    const save = vi.fn();
    vi.mocked(useDomainLabelsMutation).mockReturnValue({
      mutate: save,
      isPending: false,
    } as unknown as ReturnType<typeof useDomainLabelsMutation>);
    const screen = await render(
      <EditDomainLabelsModal domain={bodega} onClose={vi.fn()} />,
    );

    await screen
      .getByRole("button", { name: "Quitar la etiqueta env" })
      .click();
    await screen
      .getByRole("textbox", { name: "Nueva etiqueta" })
      .fill("zona=norte");
    await screen.getByRole("button", { name: "Agregar etiqueta" }).click();
    await screen.getByRole("button", { name: "Guardar" }).click();

    await expect.poll(() => save.mock.calls.length).toBe(1);
    expect(save.mock.calls[0][0]).toEqual({
      domain: bodega,
      set: { zona: "norte" },
      unset: ["env"],
    });
  });

  it("refuses a label the API wouldn't take", async () => {
    vi.mocked(useNotifications).mockReturnValue({
      addNotification: vi.fn(),
    } as unknown as ReturnType<typeof useNotifications>);
    vi.mocked(useDomainLabelsMutation).mockReturnValue({
      mutate: vi.fn(),
      isPending: false,
    } as unknown as ReturnType<typeof useDomainLabelsMutation>);
    const screen = await render(
      <EditDomainLabelsModal
        domain={{ name: "bodega", xh_href: bodega.xh_href }}
        onClose={vi.fn()}
      />,
    );

    await screen.getByRole("textbox", { name: "Nueva etiqueta" }).fill("a/b=1");
    await screen.getByRole("button", { name: "Agregar etiqueta" }).click();

    await expect
      .element(
        screen.getByText(
          "La clave solo admite letras, números, guiones bajos, espacios, guiones y puntos",
        ),
      )
      .toBeVisible();
    await expect
      .element(screen.getByRole("button", { name: "Guardar" }))
      .toBeDisabled();
  });
});
