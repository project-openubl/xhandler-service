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
      storage_class: "default",
    });
  });

  it("asks for the bucket only with an S3 storage", async () => {
    await expect(
      domainFormSchema.validate({ name: "bodega", storage_class: "default" }),
    ).resolves.toBeTruthy();
    await expect(
      domainFormSchema.validate({ name: "bodega", storage_class: "s3" }),
    ).rejects.toThrow("Ingresa el bucket");
  });

  it("wants both keys or none", async () => {
    await expect(
      migrateSchema.validate({
        storage_class: "s3",
        storage_settings: {
          endpoint: "https://s3.example.pe",
          bucket: "bodega",
          access_key: "AKID",
        },
      }),
    ).rejects.toThrow(
      "Escribe la clave de acceso y la clave secreta, o ninguna",
    );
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
