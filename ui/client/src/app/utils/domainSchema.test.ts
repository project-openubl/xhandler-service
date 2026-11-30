import { describe, expect, it } from "vitest";

import { domainSchema } from "./domainSchema";

describe("domainSchema", () => {
  it("refuses pulpcore's reserved names in any case", async () => {
    for (const name of ["api", "Content"]) {
      await expect(domainSchema.validate({ name })).rejects.toThrow(
        "El nombre no puede ser «api» ni «content»",
      );
    }
    await expect(domainSchema.validate({ name: "apis" })).resolves.toEqual({
      name: "apis",
      description: "",
    });
  });
});
