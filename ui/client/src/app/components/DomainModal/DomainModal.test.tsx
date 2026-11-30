import { AxiosError, type AxiosResponse } from "axios";
import { describe, expect, it, vi } from "vitest";
import { render } from "vitest-browser-react";

import type { Domain } from "@app/client/xhandler";
import { useNotifications } from "@app/hooks/useNotifications";
import {
  useCreateDomainMutation,
  useDomainUpdateMutation,
} from "@app/queries/xhandler/domains";

import { DomainModal } from "./DomainModal";

vi.mock(import("@app/hooks/useNotifications"), () => ({
  useNotifications: vi.fn(),
}));
vi.mock(import("@app/queries/xhandler/domains"), () => ({
  useCreateDomainMutation: vi.fn(),
  useDomainUpdateMutation: vi.fn(),
}));

type CreateOptions = Parameters<typeof useCreateDomainMutation>[0];

const setUp = () => {
  vi.mocked(useNotifications).mockReturnValue({
    addNotification: vi.fn(),
  } as unknown as ReturnType<typeof useNotifications>);
  const create = vi.fn();
  const update = vi.fn();
  const captured: { create?: CreateOptions } = {};
  vi.mocked(useCreateDomainMutation).mockImplementation((options) => {
    captured.create = options;
    return { mutate: create, isPending: false } as unknown as ReturnType<
      typeof useCreateDomainMutation
    >;
  });
  vi.mocked(useDomainUpdateMutation).mockReturnValue({
    mutate: update,
    isPending: false,
  } as unknown as ReturnType<typeof useDomainUpdateMutation>);
  return { create, update, captured };
};

const s3Domain: Domain = {
  id: "d1",
  name: "bodega",
  description: "Bodega SAC",
  labels: { env: "prod" },
  storage_class: "s3",
  storage_settings: {
    endpoint: "https://s3.example.pe",
    bucket: "bodega-files",
    region: "us-east-1",
    has_credentials: true,
  },
  redirect_to_object_storage: true,
  permissions: ["xhandler.change_domain"],
};

describe("DomainModal", () => {
  it("creates a domain with labels and its own S3 bucket", async () => {
    const { create } = setUp();
    const screen = await render(<DomainModal isOpen onClose={vi.fn()} />);

    await screen
      .getByRole("textbox", { name: "Nombre", exact: true })
      .fill("bodega");
    await screen
      .getByRole("textbox", { name: "Nueva etiqueta" })
      .fill("env=prod");
    await screen.getByRole("button", { name: "Agregar etiqueta" }).click();
    await screen
      .getByRole("combobox", { name: "Almacenamiento" })
      .selectOptions("Un bucket S3 propio");
    await screen
      .getByRole("textbox", { name: "URL del servicio S3" })
      .fill("https://s3.example.pe");
    await screen.getByRole("textbox", { name: "Bucket" }).fill("bodega-files");
    await screen.getByRole("textbox", { name: "Clave de acceso" }).fill("AKID");
    await screen.getByLabelText("Clave secreta").fill("SECRET");
    await screen.getByRole("button", { name: "Crear" }).click();

    await expect.poll(() => create.mock.calls.length).toBe(1);
    expect(create.mock.calls[0][0]).toEqual({
      name: "bodega",
      description: undefined,
      labels: { env: "prod" },
      storage_class: "s3",
      storage_settings: {
        endpoint: "https://s3.example.pe",
        bucket: "bodega-files",
        region: undefined,
        access_key: "AKID",
        secret_key: "SECRET",
      },
      redirect_to_object_storage: true,
    });
  });

  it("refuses pulpcore's reserved names", async () => {
    const { create } = setUp();
    const screen = await render(<DomainModal isOpen onClose={vi.fn()} />);

    await screen
      .getByRole("textbox", { name: "Nombre", exact: true })
      .fill("api");
    await screen.getByRole("button", { name: "Crear" }).click();

    await expect
      .element(screen.getByText("El nombre no puede ser «api» ni «content»"))
      .toBeVisible();
    expect(create).not.toHaveBeenCalled();
  });

  it("asks for the bucket of an S3 storage", async () => {
    const { create } = setUp();
    const screen = await render(<DomainModal isOpen onClose={vi.fn()} />);

    await screen
      .getByRole("textbox", { name: "Nombre", exact: true })
      .fill("bodega");
    await screen
      .getByRole("combobox", { name: "Almacenamiento" })
      .selectOptions("Un bucket S3 propio");
    await screen
      .getByRole("textbox", { name: "URL del servicio S3" })
      .fill("https://s3.example.pe");
    await screen.getByRole("button", { name: "Crear" }).click();

    await expect.element(screen.getByText("Ingresa el bucket")).toBeVisible();
    expect(create).not.toHaveBeenCalled();
  });

  it("shows a taken name on the name field", async () => {
    const { captured } = setUp();
    const screen = await render(<DomainModal isOpen onClose={vi.fn()} />);
    await expect
      .element(screen.getByRole("textbox", { name: "Nombre", exact: true }))
      .toBeVisible();

    captured.create?.onError?.(
      new AxiosError("Conflict", "409", undefined, undefined, {
        status: 409,
        data: {
          kind: "name_taken",
          message: "Ya existe un dominio con ese nombre.",
        },
      } as AxiosResponse),
      { name: "bodega" },
    );

    await expect
      .element(screen.getByText("Ya existe un dominio con ese nombre."))
      .toBeVisible();
  });

  it("edits only what changed, without sending the write-only keys", async () => {
    const { update } = setUp();
    const screen = await render(
      <DomainModal isOpen domain={s3Domain} onClose={vi.fn()} />,
    );

    // The keys start empty: they are never returned
    await expect
      .element(screen.getByRole("textbox", { name: "Clave de acceso" }))
      .toHaveValue("");
    await screen
      .getByRole("textbox", { name: "Descripción", exact: true })
      .fill("Bodega Norte SAC");
    await screen.getByRole("button", { name: "Guardar" }).click();

    await expect.poll(() => update.mock.calls.length).toBe(1);
    expect(update.mock.calls[0][0]).toEqual({
      domain: "bodega",
      body: { description: "Bodega Norte SAC" },
    });
  });

  it("sends the whole storage, keys included, when it changes", async () => {
    const { update } = setUp();
    const screen = await render(
      <DomainModal isOpen domain={s3Domain} onClose={vi.fn()} />,
    );

    await screen.getByRole("textbox", { name: "Bucket" }).fill("bodega-nuevo");
    await screen.getByRole("button", { name: "Guardar" }).click();

    await expect.poll(() => update.mock.calls.length).toBe(1);
    expect(update.mock.calls[0][0]).toEqual({
      domain: "bodega",
      body: {
        storage_class: "s3",
        storage_settings: {
          endpoint: "https://s3.example.pe",
          bucket: "bodega-nuevo",
          region: "us-east-1",
          access_key: undefined,
          secret_key: undefined,
        },
      },
    });
  });
});
