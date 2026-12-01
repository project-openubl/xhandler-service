import { describe, expect, it } from "vitest";

import { domainFormSchema, labelError, migrateSchema } from "./domainSchema";

describe("domainFormSchema", () => {
  it("refuses pulpcore's reserved names in any case", async () => {
    for (const name of ["api", "Content"]) {
      await expect(domainFormSchema.validate({ name })).rejects.toThrow(
        "El nombre no puede ser «api» ni «content»",
      );
    }
    await expect(
      domainFormSchema.validate({ name: "apis" }),
    ).resolves.toMatchObject({
      name: "apis",
      storage_class: "xhandler.storage.FileSystem",
    });
  });

  it("takes only pulp's storage backends", async () => {
    await expect(
      migrateSchema.validate({ storage_class: "s3", storage_settings: {} }),
    ).rejects.toThrow("Elige un almacenamiento");
    await expect(
      migrateSchema.validate({
        storage_class: "xhandler.storage.Azure",
        storage_settings: {},
      }),
    ).resolves.toBeTruthy();
  });
});

describe("labelError", () => {
  it("follows pulpcore's label rules", () => {
    expect(labelError({ key: "env", value: "prod" })).toBeNull();
    expect(labelError({ key: "zona horaria", value: "" })).toBeNull();
    expect(labelError({ key: "a/b", value: "x" })).toMatch(/La clave/);
    expect(labelError({ key: "env", value: "x(y)" })).toMatch(/paréntesis/);
  });
});
