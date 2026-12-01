import { describe, expect, it } from "vitest";

import { exportParts, exportStatus, idOfHref } from "./exports";

describe("exportParts", () => {
  it("lists the files in the order the service writes them", () => {
    expect(
      exportParts({
        output_file_info: {
          "indice.zip": { size: 100, documents: 3 },
          "documentos-0001.zip": { size: 2048 },
        },
      }),
    ).toEqual([
      { name: "indice.zip", size: 100, documents: 3 },
      { name: "documentos-0001.zip", size: 2048, documents: undefined },
    ]);
  });

  it("has no files before the export is done", () => {
    expect(exportParts({})).toEqual([]);
    expect(exportStatus({ output_file_info: {} })).toBe("pending");
    expect(
      exportStatus({ output_file_info: { "indice.zip": { size: 1 } } }),
    ).toBe("done");
  });
});

describe("idOfHref", () => {
  it("reads the id at the end of an href", () => {
    expect(
      idOfHref("/xhandler/bodega/api/v1/exporters/xhandler/domain/abc/"),
    ).toBe("abc");
    expect(idOfHref(undefined)).toBe("");
  });
});
