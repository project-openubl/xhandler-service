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
  xh_href: "/xhandler/default/api/v1/domains/01a2-d1/",
  prn: "prn:xhandler.domain:01a2-d1",
  name: "bodega",
  description: "Bodega SAC",
  xh_labels: { env: "prod" },
  storage_class: "xhandler.storage.S3",
  storage_settings: {
    bucket_name: "bodega-files",
    region_name: "us-east-1",
    endpoint_url: "https://s3.example.pe",
    querystring_auth: true,
    querystring_expire: 3600,
    hidden_fields: [
      { name: "access_key", is_set: true },
      { name: "secret_key", is_set: true },
    ],
  },
  redirect_to_object_storage: true,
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
      .selectOptions("Amazon S3");
    await screen.getByRole("textbox", { name: "Bucket" }).fill("bodega-files");
    await screen.getByLabelText("Clave de acceso").fill("AKID");
    await screen.getByLabelText("Clave secreta").fill("SECRET");
    await screen
      .getByRole("textbox", { name: "URL del servicio" })
      .fill("https://s3.example.pe");
    await screen.getByRole("button", { name: "Crear" }).click();

    await expect.poll(() => create.mock.calls.length).toBe(1);
    expect(create.mock.calls[0][0]).toEqual({
      name: "bodega",
      description: undefined,
      xh_labels: { env: "prod" },
      storage_class: "xhandler.storage.S3",
      storage_settings: {
        bucket_name: "bodega-files",
        access_key: "AKID",
        secret_key: "SECRET",
        endpoint_url: "https://s3.example.pe",
      },
      redirect_to_object_storage: true,
    });
  });

  it("creates a domain on a directory (pulp's FileSystem)", async () => {
    const { create } = setUp();
    const screen = await render(<DomainModal isOpen onClose={vi.fn()} />);

    await screen
      .getByRole("textbox", { name: "Nombre", exact: true })
      .fill("bodega");
    await screen
      .getByRole("textbox", { name: "Ubicación" })
      .fill("/var/lib/xhandler/bodega");
    await screen.getByRole("button", { name: "Crear" }).click();

    await expect.poll(() => create.mock.calls.length).toBe(1);
    expect(create.mock.calls[0][0]).toMatchObject({
      storage_class: "xhandler.storage.FileSystem",
      storage_settings: { location: "/var/lib/xhandler/bodega" },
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

  it("asks for the backend's required settings", async () => {
    const { create } = setUp();
    const screen = await render(<DomainModal isOpen onClose={vi.fn()} />);

    await screen
      .getByRole("textbox", { name: "Nombre", exact: true })
      .fill("bodega");
    await screen
      .getByRole("combobox", { name: "Almacenamiento" })
      .selectOptions("Amazon S3");
    await screen.getByRole("button", { name: "Crear" }).click();

    await expect.element(screen.getByText("Ingresa bucket")).toBeVisible();
    expect(create).not.toHaveBeenCalled();
  });

  it("shows a taken name on the name field", async () => {
    const { captured } = setUp();
    const screen = await render(<DomainModal isOpen onClose={vi.fn()} />);
    await expect
      .element(screen.getByRole("textbox", { name: "Nombre", exact: true }))
      .toBeVisible();

    captured.create?.onError?.(
      new AxiosError("Bad Request", "400", undefined, undefined, {
        status: 400,
        data: { name: ["Ya existe un dominio con ese nombre."] },
      } as AxiosResponse),
      {
        name: "bodega",
        storage_class: "xhandler.storage.FileSystem",
        storage_settings: {},
      },
    );

    await expect
      .element(screen.getByText("Ya existe un dominio con ese nombre."))
      .toBeVisible();
  });

  it("edits only what changed, without sending the stored secrets", async () => {
    const { update } = setUp();
    const screen = await render(
      <DomainModal isOpen domain={s3Domain} onClose={vi.fn()} />,
    );

    // Secrets start empty: they are never returned (hidden_fields says they are set)
    await expect
      .element(screen.getByLabelText("Clave de acceso"))
      .toHaveValue("");
    await screen
      .getByRole("textbox", { name: "Descripción", exact: true })
      .fill("Bodega Norte SAC");
    await screen.getByRole("button", { name: "Guardar" }).click();

    await expect.poll(() => update.mock.calls.length).toBe(1);
    expect(update.mock.calls[0][0]).toEqual({
      domain: s3Domain,
      body: { description: "Bodega Norte SAC" },
    });
  });

  it("sends only the changed settings, as pulpcore merges them", async () => {
    const { update } = setUp();
    const screen = await render(
      <DomainModal isOpen domain={s3Domain} onClose={vi.fn()} />,
    );

    await screen.getByRole("textbox", { name: "Bucket" }).fill("bodega-nuevo");
    await screen.getByRole("button", { name: "Guardar" }).click();

    await expect.poll(() => update.mock.calls.length).toBe(1);
    expect(update.mock.calls[0][0]).toEqual({
      domain: s3Domain,
      body: { storage_settings: { bucket_name: "bodega-nuevo" } },
    });
  });
});
