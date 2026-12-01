import { describe, expect, it, vi } from "vitest";
import { render } from "vitest-browser-react";

import type { Domain } from "@app/client/xhandler";
import { useNotifications } from "@app/hooks/useNotifications";
import { useDomainMigrateMutation } from "@app/queries/xhandler/domains";

import { DomainMigrateModal } from "./DomainMigrateModal";

vi.mock(import("@app/hooks/useNotifications"), () => ({
  useNotifications: vi.fn(),
}));
vi.mock(import("@app/queries/xhandler/domains"), () => ({
  useDomainMigrateMutation: vi.fn(),
}));

const setUp = () => {
  vi.mocked(useNotifications).mockReturnValue({
    addNotification: vi.fn(),
  } as unknown as ReturnType<typeof useNotifications>);
  const migrate = vi.fn();
  vi.mocked(useDomainMigrateMutation).mockReturnValue({
    mutate: migrate,
    isPending: false,
  } as unknown as ReturnType<typeof useDomainMigrateMutation>);
  return migrate;
};

describe("DomainMigrateModal", () => {
  it("moves a domain on a directory to an S3 bucket", async () => {
    const migrate = setUp();
    const domain: Domain = {
      name: "bodega",
      storage_class: "xhandler.storage.FileSystem",
    };
    const screen = await render(
      <DomainMigrateModal domain={domain} onClose={vi.fn()} />,
    );

    await screen.getByRole("textbox", { name: "Bucket" }).fill("bodega-files");
    await screen.getByLabelText("Clave de acceso").fill("AKID");
    await screen.getByLabelText("Clave secreta").fill("SECRET");
    await screen.getByRole("button", { name: "Migrar" }).click();

    await expect.poll(() => migrate.mock.calls.length).toBe(1);
    expect(migrate.mock.calls[0][0]).toEqual({
      domain: "bodega",
      body: {
        storage_class: "xhandler.storage.S3",
        storage_settings: {
          bucket_name: "bodega-files",
          access_key: "AKID",
          secret_key: "SECRET",
        },
      },
    });
  });

  it("asks for the target backend's required settings", async () => {
    const migrate = setUp();
    const domain: Domain = {
      name: "bodega",
      storage_class: "xhandler.storage.S3",
    };
    const screen = await render(
      <DomainMigrateModal domain={domain} onClose={vi.fn()} />,
    );

    // A domain on S3 is offered a directory first
    await screen.getByRole("button", { name: "Migrar" }).click();
    await expect.element(screen.getByText("Ingresa ubicación")).toBeVisible();
    expect(migrate).not.toHaveBeenCalled();
  });
});
