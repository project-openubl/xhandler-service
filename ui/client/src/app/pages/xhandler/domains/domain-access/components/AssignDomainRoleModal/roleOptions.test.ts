import { describe, expect, it } from "vitest";

import { roleOptions } from "./roleOptions";

describe("roleOptions", () => {
  it("offers the locked domain roles first, then the known ones, once each", () => {
    const options = roleOptions({
      known: [
        { name: "xhandler.domain_admin", description: "Administra" },
        { name: "empresa.facturador" },
      ],
      term: "",
    });
    expect(options.map((option) => option.value)).toEqual([
      "xhandler.domain_owner",
      "xhandler.domain_admin",
      "xhandler.domain_operator",
      "xhandler.domain_viewer",
      "empresa.facturador",
    ]);
    expect(options[1].description).toBe("Administra");
  });

  it("filters by the term and offers a typed name it doesn't know", () => {
    expect(
      roleOptions({ known: [], term: "viewer" }).map((option) => option.label),
    ).toEqual(["xhandler.domain_viewer", "Usar «viewer»"]);
    expect(
      roleOptions({ known: [], term: "xhandler.domain_viewer" }).map(
        (option) => option.value,
      ),
    ).toEqual(["xhandler.domain_viewer"]);
  });
});
