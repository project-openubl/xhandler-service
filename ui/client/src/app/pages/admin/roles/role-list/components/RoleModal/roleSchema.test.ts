import { describe, expect, it } from "vitest";

import { roleSchema } from "./roleSchema";

const valid = {
  name: "empresa.facturador",
  description: "",
  permissions: ["xhandler.emit_document"],
};

const errorsOf = async (values: unknown) => {
  try {
    await roleSchema.validate(values, { abortEarly: false });
    return [];
  } catch (error) {
    return (error as { errors: string[] }).errors;
  }
};

describe("roleSchema", () => {
  it("accepts a name and a permission", async () => {
    expect(await errorsOf(valid)).toEqual([]);
  });

  it("asks for a name and at least one permission", async () => {
    expect(await errorsOf({ ...valid, name: "  ", permissions: [] })).toEqual([
      "Ingresa el nombre del rol.",
      "Elige al menos un permiso.",
    ]);
  });

  it("limits the name and the description as the API does", async () => {
    expect(
      await errorsOf({
        ...valid,
        name: "r".repeat(129),
        description: "d".repeat(501),
      }),
    ).toEqual([
      "Usa como mucho 128 caracteres.",
      "Usa como mucho 500 caracteres.",
    ]);
  });
});
