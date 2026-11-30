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
  it("moves a domain on the installation's storage to its own bucket", async () => {
    const migrate = setUp();
    const domain: Domain = { name: "bodega", storage_class: "default" };
    const screen = await render(
      <DomainMigrateModal domain={domain} onClose={vi.fn()} />,
    );

    await screen
      .getByRole("textbox", { name: "URL del servicio S3" })
      .fill("https://s3.example.pe");
    await screen.getByRole("textbox", { name: "Bucket" }).fill("bodega-files");
    await screen.getByRole("button", { name: "Migrar" }).click();

    await expect.poll(() => migrate.mock.calls.length).toBe(1);
    expect(migrate.mock.calls[0][0]).toEqual({
      domain: "bodega",
      body: {
        storage_class: "s3",
        storage_settings: {
          endpoint: "https://s3.example.pe",
          bucket: "bodega-files",
          region: undefined,
          access_key: undefined,
          secret_key: undefined,
        },
      },
    });
  });

  it("offers moving a domain with its own bucket back to the installation's storage", async () => {
    const migrate = setUp();
    const domain: Domain = {
      name: "bodega",
      storage_class: "s3",
      storage_settings: { endpoint: "https://s3.example.pe", bucket: "b1" },
    };
    const screen = await render(
      <DomainMigrateModal domain={domain} onClose={vi.fn()} />,
    );

    await screen.getByRole("button", { name: "Migrar" }).click();

    await expect.poll(() => migrate.mock.calls.length).toBe(1);
    expect(migrate.mock.calls[0][0]).toEqual({
      domain: "bodega",
      body: { storage_class: "default", storage_settings: undefined },
    });
  });
});
